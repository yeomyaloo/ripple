package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
        if ("POST".equals(method)) {
            b.header("X-Ripple", "1");
        }
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return Json.parse(r.body());
    }

    @org.junit.Test
    public void 잘못_보낸_것은_서버_고장이_아니라_무엇이_틀렸는지로_답한다() throws Exception {
        com.ripple.engine.RippleEngine engine = TestSupport.engine();
        DashboardServer server = new DashboardServer(engine);
        int port = server.start(0);
        try {
            String[][] cases = {
                    {"/api/draft", "{\"request\":", "JSON 형식이 아닙니다"},
                    {"/api/rules", "{", "JSON 형식이 아닙니다"},
                    {"/api/upload?name=bad.xlsx", "not an excel file", "파일을 열지 못했습니다"},
                    {"/api/template?name=bad.docx", "garbage", "워드 파일이 아닙니다"},
                    {"/api/baseline?key=requirements&name=bad.xlsx", "garbage", "엑셀 파일을 읽지 못했습니다"},
            };
            for (String[] c : cases) {
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + c[0]))
                        .POST(HttpRequest.BodyPublishers.ofString(c[1])).header("X-Ripple", "1").build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(c[0] + " → " + r.body(), 400, r.statusCode());
                String msg = Json.parse(r.body()).path("error").asText();
                assertTrue(c[0] + " → " + msg, msg.contains(c[2]));
                assertFalse(c[0] + " → " + msg, msg.contains("Exception") || msg.contains("Source:"));
            }
        } finally {
            server.stop();
        }
    }

    /** 머리말을 마음대로 붙여 보내는 요청 — 화면이 아닌 곳에서 온 요청을 흉내 낸다. Host 는 자바가 막아 소켓으로 직접 보낸다. */
    private static int raw(int port, String method, String path, String... headers) throws Exception {
        try (java.net.Socket so = new java.net.Socket("127.0.0.1", port)) {
            StringBuilder sb = new StringBuilder(method + " " + path + " HTTP/1.1\r\n");
            boolean host = false;
            for (int i = 0; i < headers.length; i += 2) {
                sb.append(headers[i]).append(": ").append(headers[i + 1]).append("\r\n");
                host |= headers[i].equalsIgnoreCase("Host");
            }
            if (!host) {
                sb.append("Host: 127.0.0.1:").append(port).append("\r\n");
            }
            sb.append("Content-Length: 0\r\nConnection: close\r\n\r\n");
            so.getOutputStream().write(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            so.getOutputStream().flush();
            String first = new java.io.BufferedReader(new java.io.InputStreamReader(so.getInputStream(), java.nio.charset.StandardCharsets.UTF_8)).readLine();
            return Integer.parseInt(first.split(" ")[1]);
        }
    }

    @Test
    public void 화면이_아닌_곳에서_온_요청은_전부_거부한다() throws Exception {
        com.ripple.engine.RippleEngine engine = TestSupport.engine();
        DashboardServer server = new DashboardServer(engine);
        int port = server.start(0);
        try {
            long before = java.nio.file.Files.exists(engine.decisions().file()) ? java.nio.file.Files.size(engine.decisions().file()) : 0L;
            // 화면 표시(X-Ripple) 없는 쓰기 요청 — 분석 실행, 유료 실행, 프로젝트 전환, 기준 산출물, 승인, 지식 문서까지 전부
            String[] posts = {"/api/replay?cr=CR-003", "/api/start?cr=CR-003", "/api/api-run?cr=CR-003", "/api/project?root=C%3A%5C",
                "/api/project/remove?root=x", "/api/project/create?root=x&name=n&source=s", "/api/baseline?key=requirements&name=a.xlsx",
                "/api/upload?name=a.json", "/api/template?name=a.docx", "/api/draft", "/api/review?id=x", "/api/link/apply?id=x&scope=a",
                "/api/rules", "/api/knowledge/ingest?name=a.md", "/api/knowledge/status?id=x&status=approved", "/api/knowledge/remove?id=x"};
            for (String p : posts) {
                assertEquals(p, 403, raw(port, "POST", p));
                assertEquals(p + " (다른 사이트)", 403, raw(port, "POST", p, "X-Ripple", "1", "Origin", "https://evil.example.com"));
            }
            assertEquals("거부된 요청은 아무 기록도 남기지 않는다", before, java.nio.file.Files.exists(engine.decisions().file()) ? java.nio.file.Files.size(engine.decisions().file()) : 0L);

            // 읽기 — 주소(Host)가 이 컴퓨터가 아니면 화면 파일도, 자료도 주지 않는다
            assertEquals(403, raw(port, "GET", "/api/projects", "Host", "evil.example.com"));
            assertEquals(403, raw(port, "GET", "/api/overview", "Host", "evil.example.com:" + port));
            assertEquals(403, raw(port, "GET", "/", "Host", "evil.example.com"));
            // 다른 사이트 페이지가 브라우저로 보낸 읽기
            assertEquals(403, raw(port, "GET", "/api/ai-runs", "Sec-Fetch-Site", "cross-site"));
            assertEquals(403, raw(port, "GET", "/api/overview", "Sec-Fetch-Site", "same-site"));
            assertEquals(403, raw(port, "GET", "/api/overview", "Origin", "https://evil.example.com"));

            // 화면에서 온 요청은 그대로 통과
            assertEquals(200, raw(port, "GET", "/"));
            assertEquals(200, raw(port, "GET", "/api/overview"));
            assertEquals(200, raw(port, "GET", "/api/overview", "Host", "localhost:" + port, "Sec-Fetch-Site", "same-origin"));
            assertEquals(200, raw(port, "GET", "/api/overview", "Sec-Fetch-Site", "none"));
            assertEquals(200, raw(port, "POST", "/api/replay?cr=CR-003", "X-Ripple", "1", "Origin", "http://127.0.0.1:" + port));
        } finally {
            server.stop();
        }
    }

    @Test
    public void 분석_번호와_보고서_경로로_다른_파일을_읽지_못한다() throws Exception {
        com.ripple.engine.RippleEngine engine = TestSupport.engine();
        DashboardServer server = new DashboardServer(engine);
        int port = server.start(0);
        try {
            // 분석 폴더 밖에 분석 파일처럼 생긴 것을 두고, 번호에 ../ 를 넣어 읽으려는 시도
            java.nio.file.Files.writeString(engine.workDir.resolve("outside.json"), "{\"id\":\"outside\",\"crId\":\"CR-X\",\"phase\":\"DONE\"}");
            for (String bad : new String[] {"..%2Foutside", "..%5Coutside", "..%2F..%2Fpom", "C%3A%5Cx", "a%2Fb", "%00"}) {
                JsonNode r = call(port, "GET", "/api/session?id=" + bad, null);
                assertTrue(bad + " → " + r, r.path("error").asText().startsWith("없는 세션"));
                assertTrue(call(port, "GET", "/api/report?id=" + bad, null).path("error").asText().startsWith("없는 세션"));
            }

            // 분석 파일의 보고서 경로를 다른 파일로 바꿔 놓아도 그 파일은 읽지 않는다 — 분석 내용으로 다시 만든다
            String sid = call(port, "POST", "/api/replay?cr=CR-003", null).path("sessions").get(0).path("sessionId").asText();
            java.nio.file.Path secret = engine.workDir.resolve("secret.txt");
            java.nio.file.Files.writeString(secret, "SECRET-CONTENT");
            java.nio.file.Path file = engine.workDir.resolve("sessions").resolve(sid + ".json");
            com.fasterxml.jackson.databind.node.ObjectNode json = (com.fasterxml.jackson.databind.node.ObjectNode) Json.read(file);
            json.put("reportPath", secret.toAbsolutePath().toString());
            Thread.sleep(1100);
            java.nio.file.Files.writeString(file, Json.pretty(json));
            String md = call(port, "GET", "/api/report?id=" + sid, null).path("markdown").asText();
            assertTrue(md.contains("영향도 분석서"));
            assertTrue(!md.contains("SECRET-CONTENT"));

            // 주소의 % 표기가 잘못되면 연결을 끊지 않고 이유를 돌려준다
            assertEquals(400, raw(port, "GET", "/api/session?id=%zz"));
        } finally {
            server.stop();
        }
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
            assertEquals(20, crs.size());

            JsonNode session = call(port, "GET", "/api/session?id=" + sid, null);
            assertEquals("DONE", session.path("phase").asText());
            assertEquals(10, session.path("phases").size());

            assertTrue(call(port, "GET", "/api/report?id=" + sid, null).path("markdown").asText().contains("영향도 분석서"));
            assertTrue(call(port, "GET", "/api/decisions?session=" + sid, null).size() >= 10);
            assertEquals(10, call(port, "GET", "/api/overview", null).path("phases").size());

            JsonNode guide = call(port, "GET", "/api/guide", null);
            assertEquals(10, guide.path("phases").size());
            assertEquals(17, guide.path("tools").size());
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
