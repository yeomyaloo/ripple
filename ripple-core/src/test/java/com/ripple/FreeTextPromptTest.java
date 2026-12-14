package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import com.ripple.mcp.McpServer;
import com.ripple.tools.RippleTools;
import com.ripple.util.Json;
import java.util.Map;
import org.junit.Test;

/** 양식 몰라도 시작(자유 문장 → 요청서 초안) + 단계 지시문 자동 조립 + MCP 프롬프트 메뉴. */
public class FreeTextPromptTest {

    private static final String REQUEST = "골드 위에 VIP 등급을 하나 더 만들 건데 어디어디 바뀌는지 찾아 주세요. 할인은 7% 정도 생각 중이에요.";

    @Test
    public void 자유_문장으로_시작하면_요청서_초안을_만들고_빈칸은_확인_필요로_남긴다() {
        RippleEngine e = TestSupport.engine();
        Session s = e.startFromText(REQUEST, Map.of(), "test");
        assertEquals("CR-901", s.crId);
        assertTrue(s.cr.path("draft").asBoolean());
        assertEquals("[확인 필요]", Json.text(s.cr, "department"));
        assertTrue(Json.strings(s.cr, "missingFields").contains("요청 부서"));
        assertEquals("INTENT", s.phase);
        assertEquals("CR-902", e.startFromText(REQUEST, Map.of("department", "마케팅팀"), "test").crId);
        // 초안은 번호만으로 다시 분석을 시작할 수 있다 (재분석 → 연계 갱신의 전제)
        Session again = e.start("CR-901", "test");
        assertEquals("CR-901", again.crId);
        assertTrue(again.cr.path("draft").asBoolean());
        assertTrue(!again.id.equals(s.id));
        try {
            e.startFromText("VIP", Map.of(), "test");
            throw new AssertionError("짧은 문장은 거부되어야 함");
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("너무 짧습니다"));
        }
    }

    @Test
    public void 단계마다_이번_CR_맥락이_붙은_지시문을_조립한다() {
        RippleEngine e = TestSupport.engine();
        Session s = e.start("CR-001", "test");
        String intent = s.prompts.get("INTENT");
        assertTrue(intent.contains("이번 CR 맥락"));
        assertTrue("용어집 코드 용어", intent.contains("MemberGrade"));
        assertTrue("허용 변경유형", intent.contains("CODE_VALUE_ADD"));

        JsonNode gold = Replayer.gold(e, "CR-001");
        SubmitResult r = e.submit(s.id, "INTENT", gold.get("intent"));
        assertTrue(r.instruction.contains("[필수]"));
        assertTrue("필수 후보 근거", r.instruction.contains("MemberGrade.java:"));
        assertTrue("과거 CR 회고", r.instruction.contains("PCR-2025-001"));

        r = e.submit(s.id, "TRACE", gold.get("trace"));
        assertTrue("기준선 원문", r.instruction.contains("REQ-MBR-004") && r.instruction.contains("3단계로 운영한다"));
        assertTrue("계약 조항", r.instruction.contains("CON-MAINT-2025"));

        // 거부되면 사유가 들어간 지시문으로 다시 조립
        ObjectNode bad = gold.get("scope").deepCopy();
        ((ObjectNode) bad.get("quotes").get(0)).put("text", "등급은 4단계로 운영한다");
        SubmitResult rej = e.submit(s.id, "SCOPE", bad);
        assertFalse(rej.accepted);
        assertTrue(rej.instruction.contains("직전 제출이 거부된 이유"));
        assertTrue(rej.instruction.contains("[QUOTE_MATCH]"));

        assertTrue(e.submit(s.id, "SCOPE", gold.get("scope")).accepted);
        assertTrue("세션에 남김", e.get(s.id).prompts.keySet().containsAll(java.util.List.of("INTENT", "TRACE", "SCOPE", "IMPROVE")));
        // 같은 상태 → 같은 지시문 (결정론)
        assertEquals(e.get(s.id).prompts.get("IMPROVE"), e.instruction(e.get(s.id)));
    }

    @Test
    public void MCP_로_자유_문장_시작과_프롬프트_메뉴를_쓸_수_있다() {
        RippleEngine e = TestSupport.engine();
        RippleTools t = new RippleTools(e, "test");
        JsonNode r = t.call("ripple_start_session", Json.MAPPER.valueToTree(Map.of("request", REQUEST, "urgency", "상")));
        assertEquals(r.toString(), "CR-901", r.path("crId").asText());
        assertEquals("상", r.path("cr").path("urgency").asText());
        assertNotNull(r.path("draftNote").asText(null));
        assertTrue(r.path("instruction").asText().contains("MemberGrade"));
        assertTrue(t.call("ripple_start_session", Json.obj()).has("error"));

        McpServer m = new McpServer(t, "test");
        JsonNode init = m.handle(Json.MAPPER.valueToTree(Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize", "params", Map.of())));
        assertTrue(init.path("result").path("capabilities").has("prompts"));
        assertTrue(init.path("result").path("instructions").asText().contains("ripple_start_session(request)"));
        JsonNode list = m.handle(Json.MAPPER.valueToTree(Map.of("jsonrpc", "2.0", "id", 2, "method", "prompts/list")));
        assertEquals("analyze_change", list.path("result").path("prompts").get(0).path("name").asText());
        JsonNode get = m.handle(Json.MAPPER.valueToTree(Map.of("jsonrpc", "2.0", "id", 3, "method", "prompts/get",
                "params", Map.of("name", "analyze_change", "arguments", Map.of("request", REQUEST)))));
        String text = get.path("result").path("messages").get(0).path("content").path("text").asText();
        assertTrue(text.contains(REQUEST) && text.contains("ripple_start_session(request"));
    }
}
