package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.api.ApiOrchestrator;
import com.ripple.engine.RippleEngine;
import com.ripple.spec.ProjectSetup;
import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import org.junit.Test;

/** API 방식이 돈을 헛쓰지 않는다 — 받지 않는 설정으로 멈추지 않고, 잘린 답으로 제출하지 않고, 쓴 양을 숨기지 않는다. */
public class ApiCostTest {

    /** 가짜 API 서버를 붙여 한 번 돌린다. answer(요청, 몇 번째) → {status, body} */
    private static JsonNode run(RippleEngine engine, List<JsonNode> requests, BiFunction<JsonNode, Integer, Object[]> answer) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            JsonNode body = Json.parse(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            requests.add(body);
            Object[] a = answer.apply(body, requests.size());
            byte[] out = Json.compact((JsonNode) a[1]).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", "application/json");
            ex.sendResponseHeaders((Integer) a[0], out.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
        try {
            return new ApiOrchestrator(engine, "test-key", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/messages").run("CR-001");
        } finally {
            server.stop(0);
        }
    }

    private static ObjectNode reply(String stopReason, boolean toolUse) {
        ObjectNode res = Json.obj();
        res.put("stop_reason", stopReason);
        res.putObject("usage").put("input_tokens", 200).put("output_tokens", 50);
        ObjectNode blk = res.putArray("content").addObject();
        if (toolUse) {
            blk.put("type", "tool_use");
            blk.put("id", "tu_1");
            blk.put("name", "ripple_start_session");
            blk.set("input", Json.obj().put("crId", "CR-001"));
        } else {
            blk.put("type", "text");
            blk.put("text", "끝");
        }
        return res;
    }

    @Test
    public void 잘린_답은_실행하지_않고_한도를_올려_다시_받는다() throws Exception {
        RippleEngine engine = TestSupport.engine();
        List<JsonNode> requests = new ArrayList<>();
        // 1번째: 도구 호출이 길이 한도에 걸려 잘림 → 2번째(한도 2배): 정상 종료
        JsonNode run = run(engine, requests, (req, n) -> new Object[] {200, n == 1 ? reply("max_tokens", true) : reply("end_turn", false)});
        assertEquals(2, requests.size());
        assertEquals(16000, requests.get(0).path("max_tokens").asInt());
        assertEquals(32000, requests.get(1).path("max_tokens").asInt());
        assertEquals("잘린 답은 대화에 넣지 않는다", requests.get(0).path("messages").size(), requests.get(1).path("messages").size());
        assertEquals(1, run.path("truncatedRetries").asInt());
        assertTrue("잘린 도구 호출은 실행하지 않는다", run.path("sessionId").isNull());
        assertEquals("두 번 다 과금되므로 둘 다 센다", 400, run.path("inputTokens").asInt());
        assertEquals("end_turn", run.path("stopReason").asText());
    }

    @Test
    public void 한도를_올려도_잘리면_이유를_남기고_멈춘다() throws Exception {
        RippleEngine engine = TestSupport.engine();
        List<JsonNode> requests = new ArrayList<>();
        JsonNode run = run(engine, requests, (req, n) -> new Object[] {200, reply("max_tokens", true)});
        assertEquals("한 번만 올려 본다 (끝없이 다시 보내지 않는다)", 2, requests.size());
        assertFalse(run.path("completed").asBoolean());
        assertEquals("max_tokens", run.path("stopReason").asText());
        assertTrue(run.path("notes").toString(), run.path("notes").toString().contains("maxTokens 를 올리세요"));
        assertTrue(run.path("sessionId").isNull());
    }

    @Test
    public void 모델이_받지_않는_temperature_는_빼고_다시_보낸다() throws Exception {
        // 예전 설정(temperature: 0)이 남아 있는 프로젝트
        Path root = Files.createTempDirectory("api-temp").resolve("p");
        Spec base = TestSupport.spec();
        ProjectSetup.create(root, "온도 시험", base.sourceRoot().toString(), null, base.root.resolve("ripple-spec"));
        Path api = root.resolve("ripple-spec/api.yaml");
        Files.writeString(api, Files.readString(api) + "\ntemperature: 0\n");
        Files2.write(root.resolve("ripple-spec/manifest.yaml"), Spec.renderManifest(root.resolve("ripple-spec")));
        RippleEngine engine = new RippleEngine(new Spec(root));
        List<JsonNode> requests = new ArrayList<>();
        JsonNode run = run(engine, requests, (req, n) -> {
            if (req.has("temperature")) {
                ObjectNode err = Json.obj();
                err.putObject("error").put("type", "invalid_request_error").put("message", "temperature is not supported for this model");
                return new Object[] {400, err};
            }
            return new Object[] {200, reply("end_turn", false)};
        });
        assertEquals(2, requests.size());
        assertEquals(0.0, requests.get(0).path("temperature").asDouble(), 0.0);
        assertFalse(requests.get(1).has("temperature"));
        assertTrue(run.path("notes").toString(), run.path("notes").toString().contains("temperature"));
        assertEquals("거부된 요청은 세지 않는다", 200, run.path("inputTokens").asInt());
    }

    @Test
    public void 캐시로_읽은_양을_사용량에_따로_적는다() throws Exception {
        RippleEngine e = TestSupport.engine();
        e.usage().api("2026-12-18 09:00:00", "S-9", "INTENT", 300, 120, 0, 4000);
        e.usage().api("2026-12-18 09:00:05", "S-9", "TRACE", 500, 400, 4000, 900);
        JsonNode total = e.usage().summary("S-9").path("total");
        assertEquals(800, total.path("inputTokens").asInt());
        assertEquals(4000, total.path("cacheReadTokens").asInt());
        assertEquals(4900, total.path("cacheWriteTokens").asInt());
        // 캐시를 쓰지 않은 기록은 예전 모양 그대로다
        e.usage().api("2026-12-18 09:00:00", "S-8", "INTENT", 300, 120);
        assertNull(e.usage().summary("S-8").path("total").get("cacheReadTokens"));
    }
}
