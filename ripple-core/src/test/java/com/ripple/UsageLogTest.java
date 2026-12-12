package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.tools.RippleTools;
import com.ripple.util.Json;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** AI 사용량 기록 — 도구 호출마다 단계별로 남고, 실제 토큰은 API 방식에서만 잰 값으로 표시한다. */
public class UsageLogTest {

    private static ObjectNode submit(String sid, String phase, JsonNode payload) {
        ObjectNode o = Json.obj();
        o.put("sessionId", sid);
        o.put("phase", phase);
        o.set("payload", payload);
        return o;
    }

    @Test
    public void 도구를_부를_때마다_그때의_단계에_글자_수가_쌓인다() {
        RippleEngine e = TestSupport.engine();
        JsonNode gold = Replayer.gold(e, "CR-001");
        RippleTools t = new RippleTools(e, "mcp");
        JsonNode started = t.call("ripple_start_session", Json.obj().put("crId", "CR-001"));
        String id = started.path("sessionId").asText();
        // 분석 번호를 받지 않는 도구도 진행 중인 분석에 붙여 센다
        JsonNode docs = t.call("ripple_search_docs", Json.obj().put("query", "회원 등급"));
        for (String ph : Replayer.AGENT_PHASES) {
            assertTrue(t.call("ripple_submit", submit(id, ph, gold.get(ph.toLowerCase()))).path("accepted").asBoolean());
        }
        JsonNode u = e.usage().summary(id);
        List<String> phases = new ArrayList<>();
        u.path("byPhase").forEach(p -> phases.add(p.path("phase").asText()));
        assertEquals(List.of(Replayer.AGENT_PHASES), phases);
        JsonNode intent = u.path("byPhase").get(0);
        // INTENT 단계: 시작 + 검색 + 제출 = 3번, 리플이 돌려준 글자 수는 실제 결과 길이의 합
        assertEquals(3, intent.path("toolCalls").asInt());
        assertTrue(intent.path("charsToAi").asLong() >= Json.compact(started).length() + Json.compact(docs).length());
        assertEquals(Replayer.AGENT_PHASES.length + 2, u.path("total").path("toolCalls").asInt());
        long chars = u.path("total").path("charsToAi").asLong();
        assertTrue(chars > 0);
        assertEquals(Math.round(chars / 3.5), u.path("total").path("estTokensToAiMin").asLong());
        assertEquals(Math.round(chars / 1.5), u.path("total").path("estTokensToAiMax").asLong());
        // 채팅 방식은 실제 토큰을 모른다 — 잰 값이라고 하지 않는다
        assertFalse(u.path("measured").asBoolean());
        assertFalse(u.path("total").has("inputTokens"));
        assertTrue(u.path("note").asText().contains("어림"));
        JsonNode submitTool = null;
        for (JsonNode x : u.path("byTool")) {
            if ("ripple_submit".equals(x.path("tool").asText())) {
                submitTool = x;
            }
        }
        assertEquals(Replayer.AGENT_PHASES.length, submitTool.path("calls").asInt());
    }

    @Test
    public void API_방식은_실제_토큰_수를_단계별로_남기고_다른_분석과_섞이지_않는다() {
        RippleEngine e = TestSupport.engine();
        e.usage().api("2026-10-25 09:00:00", "S-1", "INTENT", 1200, 300);
        e.usage().api("2026-10-25 09:00:05", "S-1", "TRACE", 2500, 800);
        e.usage().api("2026-10-25 09:00:09", "S-2", "INTENT", 99999, 99999);
        e.usage().tool("2026-10-25 09:00:01", "S-1", "INTENT", "ripple_submit", 100, 400);
        JsonNode u = e.usage().summary("S-1");
        assertTrue(u.path("measured").asBoolean());
        assertEquals(3700, u.path("total").path("inputTokens").asInt());
        assertEquals(1100, u.path("total").path("outputTokens").asInt());
        assertEquals(1200, u.path("byPhase").get(0).path("inputTokens").asInt());
        assertEquals(1, u.path("byPhase").get(0).path("toolCalls").asInt());
        assertEquals(2500, u.path("byPhase").get(1).path("inputTokens").asInt());
        // 기록이 없는 분석은 0 으로
        assertEquals(0, e.usage().summary("없는분석").path("total").path("toolCalls").asInt());
    }
}
