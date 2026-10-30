package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.util.Json;
import com.ripple.web.DashboardServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.junit.Test;

/** 대시보드 API — 재생 → 지표·세션·분석서·결정 기록 조회, 업로드 양식 검증, 잘못된 실행 대상 거부. */
public class DashboardServerTest {
    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();

    private JsonNode call(int port, String method, String path, byte[] body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        b = "POST".equals(method)
                ? b.POST(body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body))
                : b.GET();
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return Json.parse(r.body());
    }

    @Test
    public void 재생한_결과를_화면용_API_로_조회한다() throws Exception {
        DashboardServer server = new DashboardServer(TestSupport.engine());
        int port = server.start(0);
        try {
            JsonNode replay = call(port, "POST", "/api/replay?cr=CR-003", null);
            assertEquals(1, replay.path("count").asInt());
            String sid = replay.path("sessions").get(0).path("sessionId").asText();

            JsonNode metrics = call(port, "GET", "/api/metrics", null);
            assertEquals(1, metrics.path("summary").path("evaluated").asInt());
            assertTrue(metrics.path("candidates").path("enforcedPrecision").asDouble() > 0.99);

            JsonNode crs = call(port, "GET", "/api/crs", null);
            assertEquals(15, crs.size());

            JsonNode session = call(port, "GET", "/api/session?id=" + sid, null);
            assertEquals("DONE", session.path("phase").asText());
            assertEquals(10, session.path("phases").size());

            assertTrue(call(port, "GET", "/api/report?id=" + sid, null).path("markdown").asText().contains("영향도 분석서"));
            assertTrue(call(port, "GET", "/api/decisions?session=" + sid, null).size() >= 10);
            assertEquals(10, call(port, "GET", "/api/overview", null).path("phases").size());

            JsonNode guide = call(port, "GET", "/api/guide", null);
            assertEquals(10, guide.path("phases").size());
            assertEquals(14, guide.path("tools").size());
            assertTrue(guide.path("systemPrompt").asText().contains("하네스"));
            for (JsonNode p : guide.path("phases")) {
                if ("AGENT".equals(p.path("actor").asText())) {
                    assertTrue(p.path("id").asText() + " 지시문", p.path("prompt").asText().length() > 20);
                }
                for (JsonNode gate : p.path("gates")) {
                    assertTrue("게이트 설명 " + gate.asText(), guide.path("gates").has(gate.asText()));
                }
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void 업로드는_양식을_검증하고_임의_경로_실행은_거부한다() throws Exception {
        DashboardServer server = new DashboardServer(TestSupport.engine());
        int port = server.start(0);
        try {
            byte[] bad = "{\"crId\":\"CR-1\",\"title\":\"\",\"urgency\":\"긴급\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            JsonNode up = call(port, "POST", "/api/upload?name=bad.json", bad);
            assertTrue(!up.path("valid").asBoolean() && up.path("errors").size() >= 3);

            byte[] xlsx = java.nio.file.Files.readAllBytes(TestSupport.root().resolve("cr/cases/CR-001.xlsx"));
            JsonNode ok = call(port, "POST", "/api/upload?name=CR-001.xlsx", xlsx);
            assertTrue(ok.path("valid").asBoolean());
            assertEquals("CR-001", ok.path("cr").path("crId").asText());

            JsonNode started = call(port, "POST", "/api/start?cr="
                    + java.net.URLEncoder.encode(ok.path("file").asText(), java.nio.charset.StandardCharsets.UTF_8), null);
            assertEquals("INTENT", started.path("phase").asText());

            String outside = Path.of("pom.xml").toAbsolutePath().toString();
            JsonNode denied = call(port, "POST", "/api/start?cr=" + java.net.URLEncoder.encode(outside, java.nio.charset.StandardCharsets.UTF_8), null);
            assertTrue(denied.path("error").asText().contains("업로드한 파일만"));
        } finally {
            server.stop();
        }
    }
}
