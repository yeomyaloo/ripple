package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Verifier;
import com.ripple.engine.RippleEngine;
import com.ripple.graph.GraphQueries;
import com.ripple.graph.GraphQueries.Candidate;
import com.ripple.harness.SchedulePlanner;
import com.ripple.spec.ProjectSetup;
import com.ripple.spec.Spec;
import com.ripple.util.Json;
import com.ripple.util.Xlsx;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Test;

/** 샘플이 아닌 새 프로젝트 — 프로그램에 실린 기본 설정으로 만들었을 때 샘플 내용이 딸려 가지 않고, 검증·분석이 막히지 않는다. */
public class NewProjectTest {

    /** enum·공통코드 없이 등급을 문자열로 비교하는 작은 프로젝트 */
    private static Path source() throws Exception {
        Path src = Files.createTempDirectory("np-src");
        Path java = src.resolve("src/main/java/shop");
        Files.createDirectories(java);
        Files.writeString(java.resolve("PetService.java"), """
                package shop;
                public class PetService {
                    public int discountRate(String grade) {
                        if ("GOLD".equals(grade)) return 10;
                        if ("SILVER".equals(grade)) return 5;
                        return 0;
                    }
                    public String label(String grade) {
                        return "GOLD".equals(grade) ? "골드" : "SILVER".equals(grade) ? "실버" : "-";
                    }
                    public String once() {
                        return "ALPHA" + "BETA";
                    }
                }
                """);
        Path tpl = src.resolve("src/main/resources/templates/pet");
        Files.createDirectories(tpl);
        Files.writeString(tpl.resolve("list.html"), """
                <html><body><form action="/pets" method="get">
                <select name="grade"><option value="GOLD">골드</option><option value="SILVER">실버</option></select>
                </form></body></html>
                """);
        return src;
    }

    private static Path create(Path src) throws Exception {
        Path root = Files.createTempDirectory("np-root").resolve("p");
        ProjectSetup.create(root, "새 프로젝트", src.toString(), null, null);
        return root;
    }

    @Test
    public void 기본_설정에서_샘플_내용을_빼고_놓는다() throws Exception {
        Path root = create(source());
        // 바꿀 곳을 하나도 놓치지 않았다 — 기본 설정의 글이 바뀌면 여기서 걸린다
        Path again = Files.createTempDirectory("np-spec");
        try (var s = Files.walk(TestSupport.root().resolve("ripple-spec"))) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                Path d = again.resolve(TestSupport.root().resolve("ripple-spec").relativize(p).toString());
                Files.createDirectories(d.getParent());
                Files.copy(p, d);
            }
        }
        java.lang.reflect.Method m = ProjectSetup.class.getDeclaredMethod("neutralize", Path.class);
        m.setAccessible(true);
        assertEquals(List.of(), m.invoke(null, again));

        StringBuilder all = new StringBuilder();
        try (var s = Files.walk(root.resolve("ripple-spec"))) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                all.append(Files.readString(p));
            }
        }
        for (String sample : List.of("REQ-INF", "REQ-SEC", "제8조", "CON-RATE", "550000", "sample-infra", "sample-artifacts", "TB_COMMON_CODE", "data.sql")) {
            assertFalse(sample, all.toString().contains(sample));
        }
        // 못 찾은 공통코드는 지어 적지 않는다
        String yaml = Files.readString(root.resolve("ripple-spec/project.yaml"));
        assertTrue(yaml, yaml.contains("# commonCodeTable:"));
        Spec spec = new Spec(root);
        assertNull(spec.projectPath("commonCodeTable"));
        assertTrue(spec.verifyManifest().toString(), spec.verifyManifest().isEmpty());
        // 단가 참고값은 비어 있다
        JsonNode rates = com.ripple.spec.RulesEditor.view(spec).path("rates");
        assertTrue(rates.toString(), rates.path("unitPrices").path("DEV").isNull());
        assertEquals("", rates.path("source").asText());
    }

    @Test
    public void 공통코드는_찾았을_때만_테이블_이름과_함께_적는다() throws Exception {
        Path src = source();
        Files.createDirectories(src.resolve("src/main/resources/db"));
        Files.writeString(src.resolve("src/main/resources/db/data.sql"),
                "INSERT INTO CMM_CODE (GRP, CD, NM) VALUES ('GRADE', 'GOLD', '골드');\nINSERT INTO CMM_CODE (GRP, CD, NM) VALUES ('GRADE', 'SILVER', '실버');\n");
        Spec spec = new Spec(create(src));
        assertEquals("CMM_CODE", spec.projectPath("commonCodeTable"));
        assertEquals("src/main/resources/db/data.sql", spec.projectPath("commonCodeData"));
        assertNotNull(new RippleEngine(spec).graph().valueSet("GRADE"));
    }

    @Test
    public void 정답셋이_없어도_검증이_끝까지_돌고_빈_소스는_이유를_말한다() throws Exception {
        RippleEngine engine = new RippleEngine(new Spec(create(source())));
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        assertTrue(new Verifier(engine, new PrintStream(buf, true, StandardCharsets.UTF_8)).run());
        String out = buf.toString(StandardCharsets.UTF_8);
        assertTrue(out, out.contains("정답셋이 없어 건너뜁니다"));
        assertTrue(out, out.contains("검증 통과"));
        assertFalse(out, out.contains("(0%)"));

        Path empty = Files.createTempDirectory("np-empty");
        RippleEngine none = new RippleEngine(new Spec(create(empty)));
        ByteArrayOutputStream buf2 = new ByteArrayOutputStream();
        Verifier v = new Verifier(none, new PrintStream(buf2, true, StandardCharsets.UTF_8));
        assertFalse(v.run());
        assertTrue(v.failures().toString(), v.failures().get(0).contains("자바 소스 0개"));
    }

    @Test
    public void 문자열로만_비교하는_값도_나열한_곳이_필수_후보로_나온다() throws Exception {
        RippleEngine engine = new RippleEngine(new Spec(create(source())));
        var sets = engine.graph().valueSets;
        assertEquals(sets.toString(), 1, sets.size());
        assertEquals(List.of("GOLD", "SILVER"), sets.get(0).values);   // 한 곳에만 있는 ALPHA·BETA 는 집합이 아니다

        // 값 집합 이름 대신 이미 있는 값 하나를 적거나, 키워드에 그 값이 있으면 된다
        for (GraphQueries.IntentInput in : List.of(new GraphQueries.IntentInput(List.of("CODE_VALUE_ADD"), List.of("등급"), "GOLD", null),
                new GraphQueries.IntentInput(List.of("CODE_VALUE_ADD"), List.of("등급", "GOLD", "PLATINUM"), null, null))) {
            List<Candidate> enforced = engine.queries().candidates(in).stream().filter(c -> c.enforced).toList();
            assertTrue(enforced.toString(), enforced.stream().anyMatch(c -> c.key.endsWith("PetService.java")));
            assertTrue(enforced.toString(), enforced.stream().anyMatch(c -> c.key.endsWith("pet/list.html")));
        }
        // 값을 모르면 예전처럼 필수 후보 없음
        assertTrue(engine.queries().candidates(new GraphQueries.IntentInput(List.of("CODE_VALUE_ADD"), List.of("등급"), null, null)).stream().noneMatch(c -> c.enforced));
    }

    @Test
    public void 일정은_등록되지_않은_절차와_인원을_가정이라고_적는다() {
        ObjectNode cr = Json.obj().put("requestDate", "2026-11-02").put("desiredDate", "2026-12-31");
        ObjectNode effort = Json.obj();
        effort.putArray("roles").addObject().put("id", "DEV").put("min", 2).put("max", 4);
        Map<String, Object> rules = Map.of("assumed", true, "team", Map.of("DEV", 2), "steps",
                Map.of("plan", Map.of("name", "계획", "days", List.of(1, 2)), "stabilize", Map.of("name", "안정화", "days", Map.of("LOW", 1))),
                "release", Map.of("emergency", List.of()));
        ObjectNode risk = Json.obj().put("level", "LOW");

        String assumed = new SchedulePlanner(rules, Map.of()).plan(cr, Json.obj(), risk, effort, null).toString();
        assertTrue(assumed, assumed.contains("운영 반영 절차(승인 회의 요일·사전 공지 기간·점검 시간)가 등록되어 있지 않아"));
        assertTrue(assumed, assumed.contains("승인 회의 목요일로 가정 [확인 필요]"));
        assertTrue(assumed, assumed.contains("투입 인원은 기본 가정 [확인 필요]"));
        assertFalse(assumed, assumed.contains("변경관리위원회 승인"));

        // 절차와 인원이 등록된 프로젝트는 그대로 사실로 적는다
        Map<String, Object> known = new java.util.HashMap<>(rules);
        known.remove("assumed");
        Map<String, Object> maint = Map.of("cab", Map.of("day", "TUE"), "regularWindow", Map.of("day", "SAT", "start", "01:00", "end", "05:00"));
        String real = new SchedulePlanner(known, maint).plan(cr, Json.obj(), risk, effort, null).toString();
        assertFalse(real, real.contains("[확인 필요]"));
        assertTrue(real, real.contains("정기 위원회 (화요일)"));
    }

    @Test
    public void 행_번호가_없는_엑셀도_읽는다() throws Exception {
        Path f = Files.createTempFile("np", ".xlsx");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f))) {
            z.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
            z.write(("<?xml version=\"1.0\"?><worksheet><sheetData>"
                    + "<row><c t=\"inlineStr\"><is><t>번호</t></is></c><c t=\"inlineStr\"><is><t>이름</t></is></c></row>"
                    + "<row><c t=\"inlineStr\"><is><t>REQ-001</t></is></c><c><v>7</v></c></row>"
                    + "</sheetData></worksheet>").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertEquals(List.of(List.of("번호", "이름"), List.of("REQ-001", "7")), Xlsx.readFirstSheet(f));
    }
}
