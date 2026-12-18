package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.api.ApiOrchestrator;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.tools.RippleTools;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * API 방식 동등성 — 같은 AI 답이면 API 방식(ApiOrchestrator)과 채팅 방식(MCP 도구)이 같은 결과를 내는가.
 * 실제 API 대신 로컬 가짜 서버가 "AI 역할"을 한다: 정해 둔 순서대로 도구 호출(tool_use)을 돌려준다.
 * 중간에 일부러 틀린 제출을 한 번 넣어, 거부가 AI에게 오류(is_error)로 되돌아가는지도 본다.
 */
public class ApiEquivalenceTest {

    @Test
    public void 앱_변경요청_API방식과_채팅방식이_같은_결과() throws Exception {
        same("CR-001");
    }

    @Test
    public void 인프라_변경요청_API방식과_채팅방식이_같은_결과() throws Exception {
        same("CR-019");
    }

    private void same(String crId) throws Exception {
        JsonNode gold = Replayer.gold(TestSupport.engine(), crId);

        // ① 채팅 방식 — MCP 도구를 직접 부른다 (Claude Code·데스크톱이 하는 것과 같은 호출)
        RippleEngine chatEngine = TestSupport.engine();
        RippleTools chat = new RippleTools(chatEngine, "mcp");
        String chatId = chat.call("ripple_start_session", Json.obj().put("crId", crId)).path("sessionId").asText();
        for (String ph : Replayer.AGENT_PHASES) {
            JsonNode r = chat.call("ripple_submit", submit(chatId, ph, gold.get(ph.toLowerCase())));
            assertTrue(crId + " " + ph + " 채팅 방식 제출 거부: " + r, r.path("accepted").asBoolean());
        }
        Session c = chatEngine.get(chatId);

        // ② API 방식 — 가짜 API 서버가 같은 순서로 도구 호출을 돌려준다
        RippleEngine apiEngine = TestSupport.engine();
        List<JsonNode> requests = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            JsonNode body = Json.parse(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            requests.add(body);
            keys.add(ex.getRequestHeaders().getFirst("x-api-key"));
            byte[] out = Json.compact(fakeModel(body, gold, crId, requests.size())).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", "application/json");
            ex.sendResponseHeaders(200, out.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
        JsonNode run;
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/messages";
            run = new ApiOrchestrator(apiEngine, "test-key", url).run(crId);
        } finally {
            server.stop(0);
        }
        assertTrue("API 방식이 끝까지 가야 함: " + run, run.path("completed").asBoolean());
        Session a = apiEngine.get(run.path("sessionId").asText());

        // ③ 결과 비교 — 단계 산출물·계산 결과가 모두 같아야 한다 (세션 번호·방식 이름만 다름)
        assertEquals(crId + " 범위 판정", c.scope, a.scope);
        assertEquals(crId + " 영향 범위", c.trace, a.trace);
        assertEquals(crId + " 개선안", c.improve, a.improve);
        assertEquals(crId + " 위험도", c.risk, a.risk);
        assertEquals(crId + " 공수", c.effort, a.effort);
        assertEquals(crId + " 일정", c.schedule, a.schedule);
        assertEquals(crId + " 산출물 대조", c.artifacts, a.artifacts);
        assertEquals(crId + " 인프라", c.infra, a.infra);
        assertEquals(crId + " 정합성", c.coherence, a.coherence);
        assertEquals(crId + " 거친 단계", c.completedPhases, a.completedPhases);
        // 세션 번호·방식 이름·임시 작업 폴더·제출 횟수(일부러 넣은 틀린 제출 1회)만 다르므로 그 부분만 맞춰 비교
        String chatReport = normalize(Files.readString(TestSupport.root().resolve(c.reportPath).normalize()), c.id, "mcp");
        String apiReport = normalize(Files.readString(TestSupport.root().resolve(a.reportPath).normalize()), a.id, "api");
        assertEquals(crId + " 분석서", chatReport, apiReport);

        // ④ API 요청 형식 — 같은 도구·같은 지시문·설정한 모델로 보냈는가, 거부가 AI에게 오류로 돌아갔는가
        JsonNode first = requests.get(0);
        assertEquals(Yaml.str(apiEngine.spec.api, "model"), first.path("model").asText());
        assertFalse("temperature 는 설정에 없으면 보내지 않는다", first.has("temperature"));
        assertEquals(apiEngine.spec.prompts.get("system"), first.path("system").get(0).path("text").asText());
        // 캐시: 고정 지시문에 지점 하나, 대화 맨 끝 블록에 지점 하나 — 요청마다 정확히 2개, 앞부분은 글자 하나 달라지지 않는다
        String prevPrefix = null;
        for (JsonNode req : requests) {
            assertEquals("ephemeral", req.path("system").get(0).path("cache_control").path("type").asText());
            JsonNode msgs = req.path("messages");
            int marks = 0;
            for (JsonNode m : msgs) {
                for (JsonNode blk : m.path("content")) {
                    marks += blk.has("cache_control") ? 1 : 0;
                }
            }
            assertEquals("대화의 캐시 지점은 하나", 1, marks);
            JsonNode lastContent = msgs.get(msgs.size() - 1).path("content");
            assertTrue("맨 끝 블록에 찍는다", lastContent.get(lastContent.size() - 1).has("cache_control"));
            String tools = Json.compact(req.path("tools")) + req.path("system").get(0).path("text").asText();
            assertTrue("도구·지시문은 매번 같다", prevPrefix == null || prevPrefix.equals(tools));
            prevPrefix = tools;
        }
        for (int i = 1; i < requests.size(); i++) {
            JsonNode before = strip(requests.get(i - 1).path("messages"));
            JsonNode now = strip(requests.get(i).path("messages"));
            for (int k = 0; k < before.size(); k++) {
                assertEquals("앞 대화는 그대로 (뒤에 붙기만 한다)", before.get(k), now.get(k));
            }
        }
        assertEquals("캐시에서 읽은 양을 기록", (requests.size() - 1) * 5000, run.path("cacheReadTokens").asInt());
        assertEquals(700, run.path("cacheWriteTokens").asInt() / requests.size());
        assertEquals(new RippleTools(apiEngine, "api").definitions().size(), first.path("tools").size());
        assertTrue("키는 헤더로만", keys.stream().allMatch("test-key"::equals));
        boolean rejectedBack = false;
        for (JsonNode req : requests) {
            JsonNode last = req.path("messages").get(req.path("messages").size() - 1);
            for (JsonNode blk : last.path("content")) {
                rejectedBack |= blk.path("is_error").asBoolean(false);
            }
        }
        assertTrue("틀린 제출이 AI에게 오류로 돌아가야 함", rejectedBack);
        assertEquals("거부 1회가 기록돼야 함", 1, a.totalRejections());
        assertTrue("토큰 사용 기록", Files.readString(apiEngine.workDir.resolve("api-runs.jsonl")).contains(a.id));
    }

    /** 캐시 지점 표시를 뗀 대화 — 지점은 차례마다 옮겨 가므로 내용만 비교한다 */
    private static JsonNode strip(JsonNode messages) {
        JsonNode copy = messages.deepCopy();
        for (JsonNode m : copy) {
            for (JsonNode blk : m.path("content")) {
                if (blk.isObject()) {
                    ((ObjectNode) blk).remove("cache_control");
                }
            }
        }
        return copy;
    }

    /** 가짜 AI — 1번째: 세션 시작, 2번째: 단계를 건너뛴 틀린 제출, 그다음: 정답 단계를 차례로. */
    private static JsonNode fakeModel(JsonNode req, JsonNode gold, String crId, int turn) {
        String sid = null;
        for (JsonNode m : req.path("messages")) {
            for (JsonNode blk : m.path("content")) {
                if ("tool_result".equals(blk.path("type").asText())) {
                    JsonNode out = Json.parse(blk.path("content").asText());
                    if (out.has("sessionId")) {
                        sid = out.path("sessionId").asText();
                    }
                }
            }
        }
        ObjectNode res = Json.obj();
        res.putObject("usage").put("input_tokens", 1000).put("output_tokens", 100)
                .put("cache_read_input_tokens", turn == 1 ? 0 : 5000).put("cache_creation_input_tokens", 700);
        res.put("stop_reason", "tool_use");
        ArrayNode content = res.putArray("content");
        ObjectNode use = content.addObject();
        use.put("type", "tool_use");
        use.put("id", "tu_" + turn);
        if (turn == 1) {
            use.put("name", "ripple_start_session");
            use.set("input", Json.obj().put("crId", crId));
        } else if (turn == 2) {
            use.put("name", "ripple_submit");
            use.set("input", submit(sid, "SCOPE", gold.get("scope")));   // INTENT 전에 SCOPE — 거부돼야 함
        } else {
            String ph = Replayer.AGENT_PHASES[turn - 3];
            use.put("name", "ripple_submit");
            use.set("input", submit(sid, ph, gold.get(ph.toLowerCase())));
        }
        return res;
    }

    private static String normalize(String report, String sid, String mode) {
        return report.replace(sid, "SID").replace(mode, "MODE").replaceAll("(?m)^- 제출 .*$", "- 제출 N").replaceAll("ripple-test[0-9]+", "WORK");
    }

    private static ObjectNode submit(String sid, String phase, JsonNode payload) {
        ObjectNode o = Json.obj();
        o.put("sessionId", sid);
        o.put("phase", phase);
        o.set("payload", payload);
        return o;
    }
}
