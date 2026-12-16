package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.deliverable.TestKit;
import com.ripple.deliverable.TestRunner;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import com.ripple.web.DashboardServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/** 화면에서 설계 올리기·시험 돌리기 — 같은 검사를 거치고, 정해진 명령만 돌리고, 이 화면의 요청만 받는다. */
public class TestRunnerTest {
    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();

    private HttpResponse<String> send(int port, String method, String path, String body, boolean fromScreen) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        b = "POST".equals(method) ? b.POST(HttpRequest.BodyPublishers.ofString(body == null ? "" : body, StandardCharsets.UTF_8)) : b.GET();
        if (fromScreen) {
            b.header("X-Ripple", "1");
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @Test
    public void 뼈대만_있는_스크립트는_테스트케이스가_없는_것으로_센다() {
        assertEquals(0, TestRunner.activeTests("// test('TC-UT-001 예시', async () => {});\nimport { test } from '@playwright/test';\n"));
        assertEquals(2, TestRunner.activeTests("test('TC-UT-001 a', async () => {});\n  test.only('TC-UT-002 b', async () => {});\n// test('x')\n"));
    }

    @Test
    public void 돌리기_전에_도구_스크립트_준비_주소를_확인한다() throws Exception {
        Path kit = Files.createTempDirectory("kit");
        assertTrue(TestRunner.check(kit, "run", "http://localhost:8080").contains("시험 도구가 없습니다"));
        assertTrue(TestRunner.check(kit, "rm -rf", "http://localhost:8080").contains("준비(prepare)와 실행(run)뿐"));
        Files.writeString(kit.resolve(TestKit.SPEC), "// 뼈대\n");
        assertNull("준비는 스크립트가 비어 있어도 된다", TestRunner.check(kit, "prepare", null));
        assertTrue(TestRunner.check(kit, "run", "http://localhost:8080").contains("테스트케이스가 없습니다"));
        Files.writeString(kit.resolve(TestKit.SPEC), "test('TC-UT-001 a', async () => {});\n");
        assertTrue(TestRunner.check(kit, "run", "localhost:8080").contains("http://"));
        assertTrue("주소에 명령을 끼워 넣지 못한다", TestRunner.check(kit, "run", "http://x/ & calc").contains("http://"));
        assertTrue(TestRunner.check(kit, "run", "http://localhost:8080").contains("먼저 '준비'"));
        Files.createDirectories(kit.resolve("node_modules/@playwright/test"));
        assertNull(TestRunner.check(kit, "run", "http://localhost:8080"));
        // 정해진 명령 — 화면에서 받은 값은 명령줄에 들어가지 않는다
        assertTrue(TestRunner.commands("run").get(0).containsAll(java.util.List.of("npx", "playwright", "test")));
        assertEquals(2, TestRunner.commands("prepare").size());
    }

    @Test
    public void 명령을_돌려_기록을_남기고_끝난_상태를_알려_준다() throws Exception {
        Path kit = Files.createTempDirectory("kit-run");
        Files.writeString(kit.resolve(TestKit.SPEC), "test('TC-UT-001 a', async () => {});\n");
        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        java.lang.reflect.Method start = TestRunner.class.getDeclaredMethod("start", Path.class, String.class, String.class, String.class, java.util.List.class);
        start.setAccessible(true);
        start.invoke(null, kit, "run", "http://localhost:1", "시험자", java.util.List.of(java.util.List.of(javaBin, "-version")));
        java.lang.reflect.Method await = TestRunner.class.getDeclaredMethod("await", Path.class, long.class);
        await.setAccessible(true);
        JsonNode st = (JsonNode) await.invoke(null, kit, 30000L);
        assertEquals("DONE", st.path("state").asText());
        assertEquals(0, st.path("exit").asInt());
        assertTrue(st.path("log").toString(), st.path("log").toString().toLowerCase().contains("version"));
        // 없는 명령은 실패로 남고 이유가 기록에 있다
        start.invoke(null, kit, "run", "http://localhost:1", "", java.util.List.of(java.util.List.of("ripple-no-such-command-xyz")));
        st = (JsonNode) await.invoke(null, kit, 30000L);
        assertEquals("FAILED", st.path("state").asText());
        assertTrue(st.path("log").toString(), st.path("log").toString().contains("돌리지 못했습니다"));
    }

    @Test
    public void 화면에서_설계를_올리고_시험_도구를_만들고_스크립트를_저장한다() throws Exception {
        com.ripple.engine.RippleEngine engine = TestSupport.engine();
        DashboardServer server = new DashboardServer(engine);
        int port = server.start(0);
        try {
            String sid = Json.parse(send(port, "POST", "/api/replay?cr=CR-003", null, false).body()).path("sessions").get(0).path("sessionId").asText();
            Session s = engine.get(sid);
            String target = s.trace.path("impacts").get(0).path("target").asText();

            JsonNode view = Json.parse(send(port, "GET", "/api/design?id=" + sid, null, false).body());
            assertEquals(s.trace.path("impacts").size(), view.path("total").asInt());
            assertEquals(0, view.path("done").asInt());

            // 이 화면에서 온 요청이 아니면 받지 않는다
            String ok = "{\"by\":\"김설계\",\"items\":[{\"target\":" + Json.MAPPER.writeValueAsString(target) + ",\"asIs\":\"지금\",\"toBe\":\"바꿀 내용\"}]}";
            assertEquals(403, send(port, "POST", "/api/design?id=" + sid, ok, false).statusCode());
            assertEquals(403, send(port, "POST", "/api/test/run?id=" + sid + "&step=prepare", null, false).statusCode());

            // 영향 추적에 없는 대상이 하나라도 있으면 전부 받지 않는다
            String bad = "{\"by\":\"김설계\",\"items\":[{\"target\":" + Json.MAPPER.writeValueAsString(target) + ",\"toBe\":\"x\"},{\"target\":\"없는/대상.java\",\"toBe\":\"y\"}]}";
            JsonNode rejected = Json.parse(send(port, "POST", "/api/design?id=" + sid, bad, true).body());
            assertFalse(rejected.path("ok").asBoolean());
            assertTrue(rejected.path("errors").toString(), rejected.path("errors").toString().contains("영향 추적에 없는 대상"));
            assertEquals(0, rejected.path("view").path("done").asInt());

            JsonNode accepted = Json.parse(send(port, "POST", "/api/design?id=" + sid, ok, true).body());
            assertTrue(accepted.toString(), accepted.path("ok").asBoolean());
            assertEquals(1, accepted.path("view").path("done").asInt());
            assertEquals("바꿀 내용", accepted.path("view").path("items").get(0).path("design").path("toBe").asText());

            // 시험 도구 → 뼈대만 있으면 돌리지 않는다 → 스크립트 저장
            JsonNode st = Json.parse(send(port, "GET", "/api/test/run?id=" + sid, null, false).body());
            assertFalse(st.path("kitReady").asBoolean());
            st = Json.parse(send(port, "POST", "/api/test/kit?id=" + sid, null, true).body());
            assertTrue(st.path("kitReady").asBoolean());
            assertEquals(0, st.path("tests").asInt());
            assertTrue(st.path("spec").asText().contains("ripple-step"));
            HttpResponse<String> run = send(port, "POST", "/api/test/run?id=" + sid + "&step=run&baseUrl=http%3A%2F%2Flocalhost%3A8080", null, true);
            assertEquals(400, run.statusCode());
            assertTrue(run.body(), run.body().contains("테스트케이스가 없습니다"));
            st = Json.parse(send(port, "POST", "/api/test/spec?id=" + sid, st.path("spec").asText() + "\ntest('TC-UT-001 예', async () => {});\n", true).body());
            assertEquals(1, st.path("tests").asInt());
            run = send(port, "POST", "/api/test/run?id=" + sid + "&step=run&baseUrl=http%3A%2F%2Flocalhost%3A8080", null, true);
            assertTrue(run.body(), run.body().contains("먼저 '준비'"));
            assertNotNull(engine.decisions());
        } finally {
            server.stop();
        }
    }
}
