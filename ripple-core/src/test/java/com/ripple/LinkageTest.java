package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.deliverable.Catalog;
import com.ripple.deliverable.DesignStore;
import com.ripple.deliverable.Linkage;
import com.ripple.deliverable.TestKit;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** 연계 갱신 — 다시 분석했을 때 이전 산출물을 범위를 골라 맞춘다. 낡은 설계·시험 결과는 이어받지 않는다. */
public class LinkageTest {
    private static JsonNode scope(ObjectNode plan, String key) {
        for (JsonNode x : plan.path("scopes")) {
            if (key.equals(x.path("key").asText())) {
                return x;
            }
        }
        throw new AssertionError("범위 없음: " + key);
    }

    private static String state(JsonNode scope, String name) {
        for (JsonNode it : scope.path("items")) {
            if (it.path("name").asText().equals(name)) {
                return it.path("state").asText();
            }
        }
        return "";
    }

    @Test
    public void 이전_분석이_없으면_이어받을_것이_없다고_말한다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        ObjectNode plan = Linkage.plan(e, s, null);
        assertFalse(plan.path("hasPrevious").asBoolean());
        assertTrue(plan.path("note").asText().contains("이전 분석이 없습니다"));
    }

    @Test
    public void 바뀐_설계와_시험_결과는_이어받지_않고_그대로인_것만_이어받는다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session old = Replayer.replay(e, "CR-001", "test");
        List<String> targets = new java.util.ArrayList<>();
        old.trace.path("impacts").forEach(im -> targets.add(im.path("target").asText()));
        assertTrue("영향 대상이 둘 이상이어야 한다", targets.size() >= 2);
        String keep = targets.get(0);
        String redo = targets.get(1);

        // 이전 분석에 설계 2건과 시험 스크립트·결과가 있다
        Path design = Files.createTempFile("design", ".json");
        Files.writeString(design, "{\"by\":\"가상설계자\",\"items\":[{\"target\":\"" + keep + "\",\"toBe\":\"그대로 쓸 설계\"},{\"target\":\"" + redo + "\",\"toBe\":\"낡을 설계\"}]}",
                StandardCharsets.UTF_8);
        assertTrue(new DesignStore(e.workDir).importFrom(old, design, e.spec, "2026-11-01 10:00:00").ok());
        Path oldKit = Catalog.kitDir(e, old);
        TestKit.write(oldKit, old, e.index(), null);
        Files.writeString(oldKit.resolve(TestKit.SPEC), "// 내가 적은 시험\n", StandardCharsets.UTF_8);
        Files.createDirectories(oldKit.resolve("run/cases"));
        Files.writeString(oldKit.resolve("run/cases/TC-UT-001.json"), "{}", StandardCharsets.UTF_8);

        // 요구사항이 바뀌어 다시 분석 — 둘째 대상의 바꿀 내용이 달라졌다
        Session now = Replayer.replay(e, "CR-001", "test");
        assertFalse(old.id.equals(now.id));
        ((ObjectNode) now.cr).put("content", Json.text(now.cr, "content") + " (범위 추가)");
        for (JsonNode im : now.trace.path("impacts")) {
            if (im.path("target").asText().equals(redo)) {
                ((ObjectNode) im).put("change", "요구사항이 바뀌어 달라진 변경 내용");
            }
        }
        ObjectNode plan = Linkage.plan(e, now, old);
        assertTrue(plan.path("hasPrevious").asBoolean());
        assertEquals(old.id, plan.path("previousId").asText());
        assertTrue(plan.path("changes").path("any").asBoolean());
        assertTrue(plan.path("changes").path("request").toString().contains("요청 내용"));
        assertEquals(1, plan.path("changes").path("changed").size());
        // 문서: 요청 내용이 바뀌었으니 달라진 문서가 있다
        assertTrue(scope(plan, "docs").path("count").asInt() >= 1);
        // 설계: 그대로인 것만 이어받고, 바뀐 것은 다시 써야 한다
        assertEquals("carry", state(scope(plan, "design"), keep));
        assertEquals("redo", state(scope(plan, "design"), redo));
        assertEquals(1, scope(plan, "design").path("count").asInt());
        // 시험: 결과는 다시, 스크립트는 이어받는다
        assertEquals("redo", state(scope(plan, "tests"), "이전 시험 결과 1건"));
        assertEquals("carry", state(scope(plan, "tests"), "이전 시험 스크립트 (" + TestKit.SPEC + ")"));
        // 계획은 아무것도 바꾸지 않는다
        assertTrue(new DesignStore(e.workDir).load(now.id).isEmpty());
        assertFalse(Files.exists(Catalog.kitDir(e, now)));
    }

    @Test
    public void 같은_프로그램을_프로그램_번호와_파일_경로로_다르게_적어도_같은_대상으로_본다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session old = Replayer.replay(e, "CR-001", "test");
        Session cur = Replayer.replay(e, "CR-001", "test");
        // 화면 템플릿이 아닌 소스 대상 둘 — 프로그램 목록에 있는 것
        java.util.List<ObjectNode[]> pairs = new java.util.ArrayList<>();
        for (int i = 0; i < old.trace.path("impacts").size(); i++) {
            ObjectNode was = (ObjectNode) old.trace.path("impacts").get(i);
            if ("SOURCE".equals(was.path("kind").asText()) && e.index().programOf(was.path("target").asText()) != null) {
                pairs.add(new ObjectNode[] {was, (ObjectNode) cur.trace.path("impacts").get(i)});
            }
        }
        assertTrue("프로그램 목록에 있는 소스 대상이 둘 이상", pairs.size() >= 2);
        String path1 = pairs.get(0)[0].path("target").asText();
        String pgm1 = e.index().programOf(path1);
        String path2 = pairs.get(1)[0].path("target").asText();
        // ① 이전은 프로그램 번호로, 새 분석은 파일 경로로  ② 이전은 역슬래시·./ 로, 새 분석은 슬래시로
        pairs.get(0)[0].put("target", pgm1);
        pairs.get(1)[0].put("target", ".\\" + path2.replace('/', '\\'));
        new DesignStore(e.workDir).importText(old, "{\"by\":\"김설계\",\"items\":[{\"target\":\"" + pgm1 + "\",\"toBe\":\"상수를 더한다\"}]}", e.spec, "2026-01-01 00:00:00");

        ObjectNode plan = Linkage.plan(e, cur, old);
        JsonNode ch = plan.path("changes");
        assertEquals(ch.toString(), 2, ch.path("renamed").size());
        String notes = ch.path("renamed").toString();
        assertTrue(notes, notes.contains("같은 프로그램입니다 (" + pgm1 + ")"));
        assertTrue(notes, notes.contains("'" + pgm1 + "', 새 분석은 '" + path1 + "'"));
        assertTrue(Json.strings(ch, "added").toString(), Json.strings(ch, "added").isEmpty());
        assertTrue(Json.strings(ch, "removed").toString(), Json.strings(ch, "removed").isEmpty());
        // 프로그램 번호로 올린 설계가 새 이름(파일 경로)의 설계로 잡힌다 — '새로 생긴 대상'이 아니고 이어받을 설계다
        boolean found = false;
        for (JsonNode it : scope(plan, "design").path("items")) {
            if (it.path("name").asText().equals(path1)) {
                found = true;
                assertFalse(it.toString(), it.path("note").asText().contains("새로 생긴"));
                assertEquals(it.toString(), "carry", it.path("state").asText());
            }
        }
        assertTrue(scope(plan, "design").toString(), found);
    }

    @Test
    public void 같은_매퍼의_다른_구문이나_닿는_곳이_여럿인_이름은_잇지_않는다() {
        RippleEngine e = TestSupport.engine();
        var index = e.index();
        // SQL 구문은 프로그램으로 잇지 않는다 — 구문 하나가 빠지고 다른 하나가 생긴 것을 같은 곳으로 보면 안 된다
        assertEquals(null, Linkage.placeOf(index, "MemberMapper"));
        assertTrue(Linkage.samePlace(e, Set.of("OrderMapper.selectOld"), Set.of("OrderMapper.selectNew")).isEmpty());
        // 프로그램 목록에 없는 파일은 파일로만 견준다 (역슬래시·./ 차이는 같은 파일)
        assertEquals("file:docs/없는/파일.md", Linkage.placeOf(index, ".\\docs\\없는\\파일.md"));
        // 같은 프로그램에 닿는 새 대상이 둘이면 어느 쪽인지 모르므로 잇지 않는다
        var p = index.programs.values().iterator().next();
        assertTrue(Linkage.samePlace(e, Set.of(p.id()), Set.of(p.path(), "./" + p.path())).isEmpty());
    }

    @Test
    public void 같은_화면을_파일_경로와_화면_번호로_다르게_적어도_같은_대상으로_본다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session old = Replayer.replay(e, "CR-001", "test");
        Session cur = Replayer.replay(e, "CR-001", "test");
        Set<String> usedTargets = new LinkedHashSet<>();
        old.trace.path("impacts").forEach(im -> usedTargets.add(im.path("target").asText()));
        // 이번 분석의 대상에 아직 없는 화면 하나
        var screen = e.index().screens.values().stream().filter(x -> !usedTargets.contains(x.id()) && !x.template().isBlank()).findFirst().orElseThrow();
        String path = "src/main/resources/templates/" + screen.template();
        // 이전 분석은 템플릿 파일 경로로, 새 분석은 화면 번호로 같은 곳을 적었다
        ObjectNode was = (ObjectNode) old.trace.path("impacts").get(0);
        ObjectNode now = (ObjectNode) cur.trace.path("impacts").get(0);
        was.put("target", path);
        now.put("target", screen.id());
        now.put("change", was.path("change").asText());

        ObjectNode plan = Linkage.plan(e, cur, old);
        JsonNode ch = plan.path("changes");
        assertEquals(1, ch.path("renamed").size());
        assertEquals(path, ch.path("renamed").get(0).path("from").asText());
        assertEquals(screen.id(), ch.path("renamed").get(0).path("to").asText());
        assertTrue(ch.path("renamed").get(0).path("note").asText().contains("같은 화면"));
        assertFalse(Json.strings(ch, "added").contains(screen.id()));
        assertFalse(Json.strings(ch, "removed").contains(path));
        assertFalse(Json.strings(ch, "changed").contains(screen.id()));
        // 설계 범위에서도 '새로 생긴 대상'이 아니다
        for (JsonNode it : scope(plan, "design").path("items")) {
            if (it.path("name").asText().equals(screen.id())) {
                assertFalse(it.path("note").asText(), it.path("note").asText().contains("새로 생긴"));
            }
        }
        // 화면설계서에 없는 경로는 잇지 않는다
        was.put("target", "src/main/resources/templates/없는/화면.html");
        assertEquals(0, Linkage.plan(e, cur, old).path("changes").path("renamed").size());
    }

    @Test
    public void 고른_범위만_갱신하고_모르는_범위는_거부한다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session old = Replayer.replay(e, "CR-001", "test");
        String keep = old.trace.path("impacts").get(0).path("target").asText();
        Path design = Files.createTempFile("design", ".json");
        Files.writeString(design, "{\"by\":\"가상설계자\",\"items\":[{\"target\":\"" + keep + "\",\"toBe\":\"그대로 쓸 설계\"}]}", StandardCharsets.UTF_8);
        assertTrue(new DesignStore(e.workDir).importFrom(old, design, e.spec, "2026-11-01 10:00:00").ok());
        Path oldKit = Catalog.kitDir(e, old);
        TestKit.write(oldKit, old, e.index(), null);
        Files.writeString(oldKit.resolve(TestKit.SPEC), "// 내가 적은 시험\n", StandardCharsets.UTF_8);
        Files.createDirectories(oldKit.resolve("run/cases"));
        Files.writeString(oldKit.resolve("run/cases/TC-UT-001.json"), "{}", StandardCharsets.UTF_8);
        Thread.sleep(1100);   // 분석 번호는 초 단위 — 다음 분석이 뒤에 오도록
        Session now = Replayer.replay(e, "CR-001", "test");
        assertEquals(old.id, Linkage.previous(e, now).id);

        try {
            Linkage.apply(e, now, Set.of("everything"), "2026-11-02 10:00:00");
            org.junit.Assert.fail();
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("모르는 범위"));
        }
        // 설계만 고르면 설계만 — 시험 폴더와 문서는 생기지 않는다
        ObjectNode r = Linkage.apply(e, now, new LinkedHashSet<>(List.of("design")), "2026-11-02 10:00:00");
        assertEquals(1, r.path("done").size());
        assertEquals(1, new DesignStore(e.workDir).load(now.id).size());
        assertFalse(Files.exists(Catalog.kitDir(e, now)));
        assertFalse(Files.exists(e.workDir.resolve("deliverables").resolve(now.id)));
        // 시험·문서를 고르면: 스크립트는 오고(새 시험 항목 안내가 붙는다) 결과는 오지 않는다
        Linkage.apply(e, now, new LinkedHashSet<>(List.of("tests", "docs")), "2026-11-02 10:05:00");
        String spec = Files.readString(Catalog.kitDir(e, now).resolve(TestKit.SPEC), StandardCharsets.UTF_8);
        assertTrue(spec.contains("이전 분석(" + old.id + ")에서 이어받은") && spec.contains("// 내가 적은 시험"));
        assertFalse(Files.exists(Catalog.kitDir(e, now).resolve("run")));
        try (var st = Files.list(e.workDir.resolve("deliverables").resolve(now.id))) {
            assertTrue(st.anyMatch(p -> p.toString().endsWith(".docx")));
        }
        ArrayNode none = (ArrayNode) Linkage.plan(e, now).path("scopes");
        assertEquals(0, none.get(1).path("count").asInt());   // 다시 계획하면 이어받을 설계가 남아 있지 않다
    }
}
