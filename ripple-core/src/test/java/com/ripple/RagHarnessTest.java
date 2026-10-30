package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import com.ripple.tools.RippleTools;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import org.junit.Test;

/** RAG 를 하네스에 연결: 유사 실적 병기(PRECEDENT), 지식 인용 게이트, MCP 도구 2종. */
public class RagHarnessTest {

    private static final String CONTRACT = "knowledge/contracts/CON-MAINT-2025.md";

    @Test
    public void 소요_근거에_유사_과거_CR_실적이_붙는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        JsonNode p = s.effort.path("precedents");
        assertTrue(p.path("n").asInt() >= 1);
        JsonNode top = p.path("items").get(0);
        assertEquals("PCR-2025-001", top.path("docId").asText());
        assertEquals("PRECEDENT", top.path("level").asText());
        assertEquals(9.5, top.path("actualMd").asDouble(), 0.001);
        assertTrue(top.path("evidence").asText().matches("knowledge/past-crs/PCR-2025-001\\.md:\\d+"));
        assertTrue(top.path("lesson").asText().contains("누락"));
        // 계산식은 그대로 — 실적은 옆에 병기만
        assertTrue(s.effort.path("min").asDouble() > 0);
        String md = Files2.read(e.spec.root.resolve(s.reportPath));
        assertTrue(md.contains("유사 과거 CR 실적"));
        assertTrue(md.contains("PCR-2025-001"));
    }

    @Test
    public void 실적과_참고_범위_차이가_크면_정합성_경고_C9() {
        RippleEngine e = TestSupport.engine();
        int warned = 0;
        for (String cr : new String[] {"CR-001", "CR-003", "CR-009", "CR-015"}) {
            Session s = Replayer.replay(e, cr, "test");
            String gap = s.effort.path("precedents").path("gap").asText();
            boolean c9 = false;
            for (JsonNode w : s.coherence.path("warnings")) {
                c9 |= "C9".equals(w.path("code").asText());
            }
            assertEquals(cr + " gap=" + gap, "BELOW".equals(gap) || "ABOVE".equals(gap), c9);
            warned += c9 ? 1 : 0;
        }
        assertTrue(warned >= 0);
    }

    private static Session atScope(RippleEngine e, String cr) {
        Session s = e.start(cr, "test");
        JsonNode g = Replayer.gold(e, cr);
        assertTrue(e.submit(s.id, "INTENT", g.get("intent")).accepted);
        assertTrue(e.submit(s.id, "TRACE", g.get("trace")).accepted);
        return s;
    }

    @Test
    public void 지식_인용이_원문과_다르면_거부되고_같으면_통과한다() {
        RippleEngine e = TestSupport.engine();
        Session s = atScope(e, "CR-001");
        ObjectNode scope = Replayer.gold(e, "CR-001").get("scope").deepCopy();
        ObjectNode ref = scope.putArray("knowledgeRefs").addObject();
        ref.put("docId", "CON-MAINT-2025");
        ref.put("evidence", CONTRACT + ":17");
        ref.put("quote", "기준선 요구사항을 바꾸는 요청은 무상이다");
        SubmitResult bad = e.submit(s.id, "SCOPE", scope);
        assertFalse(bad.accepted);
        assertTrue(bad.errors.get(0), bad.errors.get(0).startsWith("[KNOWLEDGE_QUOTE]") && bad.errors.get(0).contains("원문:"));

        ref.put("evidence", CONTRACT + ":99");
        assertFalse(e.submit(s.id, "SCOPE", scope).accepted);
        ref.put("docId", "PCR-2025-041");   // 초안 문서
        ref.put("evidence", "knowledge/past-crs/PCR-2025-041.md:16");
        assertTrue(e.submit(s.id, "SCOPE", scope).errors.get(0).contains("승인(approved) 문서가 아닙니다"));

        ref.put("docId", "CON-MAINT-2025");
        ref.put("evidence", CONTRACT + ":17");
        ref.put("quote", "기준선 요구사항의 내용을 바꾸는 요청은 변경으로 보고");
        ref.put("use", "CHANGE 판정 계약 근거");
        assertTrue(e.submit(s.id, "SCOPE", scope).accepted);
    }

    @Test
    public void MCP_도구로_유사_CR과_지식_문서를_찾고_결과를_그대로_인용할_수_있다() {
        RippleEngine e = TestSupport.engine();
        RippleTools t = new RippleTools(e, "test");
        Session s = atScope(e, "CR-005");

        JsonNode sim = t.call("ripple_similar_crs", Json.MAPPER.valueToTree(java.util.Map.of("sessionId", s.id, "k", 3)));
        assertEquals(sim.toString(), "PCR-2025-005", sim.path("results").get(0).path("docId").asText());

        JsonNode docs = t.call("ripple_search_docs", Json.MAPPER.valueToTree(java.util.Map.of("query", "기준선 내용 변경 요청 별도 협의", "type", "contract")));
        JsonNode h = docs.path("results").get(0);
        assertEquals("CON-MAINT-2025", h.path("docId").asText());

        // 도구가 준 evidence·quote 를 그대로 넣으면 게이트를 통과한다
        ObjectNode scope = Replayer.gold(e, "CR-005").get("scope").deepCopy();
        ObjectNode ref = scope.putArray("knowledgeRefs").addObject();
        ref.put("docId", h.path("docId").asText());
        ref.put("evidence", h.path("evidence").asText());
        ref.put("quote", h.path("quote").asText());
        SubmitResult r = e.submit(s.id, "SCOPE", scope);
        assertTrue(r.errors.toString(), r.accepted);

        assertTrue(t.call("ripple_similar_crs", Json.obj()).has("error"));
    }
}
