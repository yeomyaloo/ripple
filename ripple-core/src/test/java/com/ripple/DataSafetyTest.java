package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.TemplateRegistry;
import com.ripple.engine.RippleEngine;
import com.ripple.index.BaselineArtifacts;
import com.ripple.spec.ProjectSetup;
import com.ripple.spec.RulesEditor;
import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import com.ripple.util.XlsxWriter;
import com.ripple.web.DashboardServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

/** 저장이 자료를 망가뜨리지 않는다 — 쓰다 만 파일, 말없이 사라지는 분석, 반만 바뀐 설정, 동시에 올린 것의 유실. */
public class DataSafetyTest {

    private static Spec project(String name) throws Exception {
        Path root = Files.createTempDirectory(name).resolve("p");
        Spec base = TestSupport.spec();
        ProjectSetup.create(root, name, base.sourceRoot().toString(), null, base.root.resolve("ripple-spec"));
        return new Spec(root);
    }

    @Test
    public void 쓰는_도중에_읽어도_반쯤_쓴_파일은_보이지_않는다() throws Exception {
        Path f = Files.createTempDirectory("atomic").resolve("session.json");
        ObjectNode big = Json.obj();
        ArrayNode arr = big.putArray("items");
        for (int i = 0; i < 20000; i++) {
            arr.addObject().put("n", i).put("text", "변경 대상 " + i);
        }
        Json.write(f, big);
        AtomicBoolean stop = new AtomicBoolean();
        AtomicInteger reads = new AtomicInteger();
        List<String> torn = new ArrayList<>();
        Thread reader = new Thread(() -> {
            while (!stop.get()) {
                try {
                    String text = Files.readString(f);
                    if (Json.parse(text).path("items").size() != 20000) {
                        torn.add("항목 수가 다름");
                    }
                    reads.incrementAndGet();
                } catch (java.nio.file.NoSuchFileException | java.nio.file.AccessDeniedException e) {
                    // 바꿔치기하는 순간 — 파일이 없거나 잠깐 막히는 것은 깨진 것이 아니다
                } catch (Exception e) {
                    torn.add(e.toString());
                }
            }
        });
        reader.start();
        for (int i = 0; i < 40; i++) {
            Json.write(f, big);
        }
        stop.set(true);
        reader.join();
        assertTrue("읽은 횟수 " + reads.get(), reads.get() > 0);
        assertEquals(List.of(), torn);
        try (var s = Files.list(f.getParent())) {
            assertEquals("임시 파일이 남지 않는다", List.of("session.json"), s.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    public void 깨진_분석_파일은_없는_분석과_구별하고_화면에_알린다() throws Exception {
        RippleEngine engine = TestSupport.engine();
        DashboardServer server = new DashboardServer(engine);
        int port = server.start(0);
        HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
        try {
            HttpResponse<String> replay = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/replay?cr=CR-003"))
                    .POST(HttpRequest.BodyPublishers.noBody()).header("X-Ripple", "1").build(), HttpResponse.BodyHandlers.ofString());
            String good = Json.parse(replay.body()).path("sessions").get(0).path("sessionId").asText();
            Path dir = engine.workDir.resolve("sessions");
            Files.writeString(dir.resolve("CR-900-empty.json"), "");                                  // 쓰다 죽어 비어 버린 파일
            Files.writeString(dir.resolve("CR-901-cut.json"), "{\"id\":\"CR-901-cut\",\"crId\":\"CR-9");   // 중간에 잘린 파일

            for (String id : List.of("CR-900-empty", "CR-901-cut")) {
                try {
                    engine.get(id);
                    fail(id);
                } catch (RippleEngine.BrokenSession e) {
                    assertTrue(e.getMessage(), e.getMessage().contains("깨져 읽지 못했습니다"));
                }
            }
            try {
                engine.get("CR-999-none");
                fail();
            } catch (IllegalArgumentException e) {
                assertTrue(e.getMessage().startsWith("없는 세션"));
            }

            JsonNode overview = Json.parse(http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/overview")).build(),
                    HttpResponse.BodyHandlers.ofString()).body());
            assertEquals("[\"CR-900-empty.json\",\"CR-901-cut.json\"]", overview.path("brokenSessions").toString());
            JsonNode list = Json.parse(http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/sessions")).build(),
                    HttpResponse.BodyHandlers.ofString()).body());
            assertTrue(list.toString(), list.toString().contains(good));           // 멀쩡한 분석은 그대로 보인다
            assertEquals("", Files.readString(dir.resolve("CR-900-empty.json")));  // 깨진 파일은 지우지도 고치지도 않는다
        } finally {
            server.stop();
        }
    }

    private static ObjectNode body(Spec spec) {
        JsonNode v = RulesEditor.view(spec);
        ObjectNode b = Json.obj();
        b.set("rates", v.path("rates").deepCopy());
        ObjectNode e = (ObjectNode) v.path("effort").deepCopy();
        ObjectNode shares = e.putObject("shares");
        v.path("effort").path("roles").forEach(r -> shares.put(r.path("id").asText(), r.path("share").asDouble()));
        b.set("effort", e);
        return b;
    }

    @Test
    public void 손으로_고친_단가_파일도_구역을_제대로_찾아_바꾼다() throws Exception {
        Spec spec = project("rules-hand");
        Path effort = spec.root.resolve("ripple-spec/rules/effort-reference.yaml");
        // 사람이 구역 안에 빈 줄과 맨 왼쪽 주석을 넣고, 역할 목록을 들여쓰지 않고 적었다
        String text = Files.readString(effort).replace("\r\n", "\n");
        text = text.replaceFirst("(?m)^units:\\n(  \\S.*\\n)", "units:\n$1\n# 아래는 작년 값에서 올린 것\n");
        text = text.replaceAll("(?m)^  - \\{id: (DEV|QA|PM), name: ([^,]+), share: ([0-9.]+)\\}$", "- {id: $1, name: $2, share: $3}");
        Files.writeString(effort, text);
        Files2.write(spec.root.resolve("ripple-spec/manifest.yaml"), Spec.renderManifest(spec.root.resolve("ripple-spec")));
        spec = new Spec(spec.root);
        JsonNode before = RulesEditor.view(spec);

        ObjectNode b = body(spec);
        ((ObjectNode) b.path("effort").path("units").path("SQL")).set("change", Json.arr().add(0.25).add(0.75));
        ObjectNode r = RulesEditor.save(spec, b, spec.root.resolve("work"), "h1");
        assertTrue(r.toString(), r.path("ok").asBoolean());
        JsonNode after = RulesEditor.view(new Spec(spec.root));
        assertEquals("[0.25,0.75]", after.path("effort").path("units").path("SQL").path("change").toString());
        // 고치지 않은 값은 그대로 — 구역 끝을 잘못 찾아 옛 줄이 남거나 다른 구역이 지워지지 않았다
        ((ObjectNode) before.path("effort").path("units").path("SQL")).set("change", Json.arr().add(0.25).add(0.75));
        assertEquals(before.path("effort"), after.path("effort"));
        assertEquals(before.path("rates"), after.path("rates"));
        assertEquals(1, Files.readString(effort).split("(?m)^units:", -1).length - 1);

        // 같은 시각 표시로 또 저장해도 앞의 백업을 덮어쓰지 않는다
        ((ObjectNode) b.path("effort").path("units").path("SQL")).set("change", Json.arr().add(0.5).add(1.0));
        ObjectNode r2 = RulesEditor.save(new Spec(spec.root), b, spec.root.resolve("work"), "h1");
        assertTrue(r2.toString(), r2.path("ok").asBoolean());
        try (var s = Files.list(spec.root.resolve("work/rules-history"))) {
            assertEquals(List.of("h1-2-effort-reference.yaml", "h1-effort-reference.yaml"), s.map(p -> p.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    public void 고친_글이_안전하지_않으면_이유를_댄다() {
        Map<String, String> block = new LinkedHashMap<>();
        block.put("b", "b: [1, 2]\n");
        assertNull(RulesEditor.unsafe("x.yaml", "a: 1\nb: [0, 1]\nc: 3\n", "a: 1\nb: [1, 2]\nc: 3\n", block));
        assertTrue(RulesEditor.unsafe("x.yaml", "a: 1\nb: [0, 1]\nc: 3\n", "a: 1\nb: [1, 2]\n", block).contains("'c' 구역이 사라집니다"));
        assertTrue(RulesEditor.unsafe("x.yaml", "a: 1\nb: [0, 1]\nc: 3\n", "a: 2\nb: [1, 2]\nc: 3\n", block).contains("'a' 구역(고치지 않는 곳)이 달라집니다"));
        assertTrue(RulesEditor.unsafe("x.yaml", "a: 1\nb: [0, 1]\n", "a: 1\nb: [1, 2, 9]\n", block).contains("적으려던 값과 다르게 읽힙니다"));
        assertNotNull(RulesEditor.unsafe("x.yaml", "a: 1\nb: [0, 1]\n", "a: 1\nb: [1, 2\n  : :\n", block));
    }

    @Test
    public void 기준_산출물을_다시_올리면_옛_파일은_남고_자리는_비지_않는다() throws Exception {
        Spec spec = project("base-again");
        XlsxWriter w1 = new XlsxWriter();
        w1.sheet("요구사항").row("요구사항ID", "요구사항명", "내용").row("REQ-001", "목록", "목록을 조회한다");
        BaselineArtifacts.add(spec, "requirements", "v1.xlsx", w1.toBytes(), "s1");
        Path target = spec.artifact("requirements");
        byte[] first = Files.readAllBytes(target);
        XlsxWriter w2 = new XlsxWriter();
        w2.sheet("요구사항").row("요구사항ID", "요구사항명", "내용").row("REQ-001", "목록", "목록을 조회한다").row("REQ-002", "등록", "등록한다");
        ObjectNode r = BaselineArtifacts.add(spec, "requirements", "v2.xlsx", w2.toBytes(), "s2");
        assertEquals(2, r.path("rows").asInt());
        assertArrayEquals(first, Files.readAllBytes(spec.root.resolve(r.path("replaced").asText())));
        assertEquals(2, com.ripple.util.Xlsx.readFirstSheet(target).size() - 1);
        // 읽지 못하는 파일을 올리면 자리의 파일은 그대로다
        try {
            BaselineArtifacts.add(spec, "requirements", "bad.xlsx", "엑셀 아님".getBytes(StandardCharsets.UTF_8), "s3");
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals(2, com.ripple.util.Xlsx.readFirstSheet(target).size() - 1);
        }
    }

    private static void assertArrayEquals(byte[] a, byte[] b) {
        org.junit.Assert.assertArrayEquals(a, b);
    }

    @Test
    public void 템플릿을_등록해도_다른_산출물에_손으로_적은_항목은_남는다() throws Exception {
        Path root = Files.createTempDirectory("tpl-keep");
        Files.writeString(root.resolve(TemplateRegistry.FILE),
                "requirement:\n  file: \"templates/requirement-a.docx\"\n  source: \"a.docx\"\n  owner: \"품질팀\"\n");
        Path docx = Files.createTempFile("b", ".docx");
        Files.write(docx, new byte[] {1, 2, 3});
        TemplateRegistry.register(root, Deliverables.CUTOVER, docx, "b.docx", false, null);
        String yaml = Files.readString(root.resolve(TemplateRegistry.FILE));
        assertTrue(yaml, yaml.contains("owner: \"품질팀\""));
        assertTrue(yaml, yaml.contains(Deliverables.CUTOVER + ":"));
    }

    @Test
    public void 읽고_합치고_쓰는_일은_동시에_해도_하나도_잃지_않는다() throws Exception {
        Path f = Files.createTempDirectory("lock").resolve("merged.json");
        Json.write(f, Json.arr());
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<?>> jobs = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            int who = t;
            jobs.add(pool.submit(() -> {
                for (int i = 0; i < 25; i++) {
                    int n = i;
                    Files2.withLock(f, () -> {
                        ArrayNode all = (ArrayNode) Json.read(f);
                        all.add(who + "-" + n);
                        Json.write(f, all);
                        return null;
                    });
                }
            }));
        }
        for (Future<?> j : jobs) {
            j.get();
        }
        pool.shutdown();
        assertEquals(200, Json.read(f).size());
        assertFalse(Files.exists(f.resolveSibling(".merged.json.lock")));   // 잠금 파일을 프로젝트 폴더에 두지 않는다
    }
}
