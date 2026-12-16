package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.DesignStore;
import com.ripple.deliverable.Doc;
import com.ripple.deliverable.DocRenderer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Test;

/** 분석설계서 — 현행 코드는 소스에서 그대로, 설계는 올린 것만. 범위 밖 설계와 없는 근거는 받지 않는다. */
public class DesignTest {

    private static Doc.Table table(Doc d, String key) {
        for (Doc.Section s : d.sections) {
            for (Doc.Table t : s.tables) {
                if (t.key.equals(key)) {
                    return t;
                }
            }
        }
        throw new AssertionError("표 없음: " + key);
    }

    private static String cell(Doc.Table t, String item) {
        for (List<String> r : t.rows) {
            if (r.get(0).startsWith(item)) {
                return r.get(1);
            }
        }
        throw new AssertionError("항목 없음: " + item);
    }

    private static Path file(String by, ObjectNode... items) throws Exception {
        ObjectNode o = Json.obj();
        o.put("by", by);
        ArrayNode a = o.putArray("items");
        for (ObjectNode i : items) {
            a.add(i);
        }
        Path p = Files.createTempFile("design", ".json");
        Files.writeString(p, Json.pretty(o), StandardCharsets.UTF_8);
        return p;
    }

    private static ObjectNode item(String target, String toBe, String... refs) {
        ObjectNode o = Json.obj();
        o.put("target", target);
        o.put("asIs", "지금 동작");
        o.put("toBe", toBe);
        ArrayNode a = o.putArray("refs");
        for (String r : refs) {
            a.add(r);
        }
        return o;
    }

    @Test
    public void 설계를_올리기_전에는_현행_코드만_있고_설계_칸은_비어_있다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Doc d = new Deliverables(e.spec, e.index()).designs(new DesignStore(e.workDir)).build(s, Deliverables.DESIGN);
        assertEquals("분석설계서", d.title);
        JsonNode first = s.trace.path("impacts").get(0);
        Doc.Table tg = table(d, "targets");
        assertEquals(s.trace.path("impacts").size(), tg.rows.size());
        assertEquals(List.of("D-01", "프로그램", first.path("target").asText(), first.path("change").asText(), first.path("evidence").asText()),
                tg.rows.get(0).subList(0, 5));
        assertEquals("UT-01", tg.rows.get(0).get(tg.columnKeys.indexOf("test")));
        // 현행 코드 = 근거 줄 주변을 소스에서 그대로. 근거 줄에 ▶ 표시와 줄 번호
        Doc.Table t1 = table(d, "detail01");
        String[] ev = first.path("evidence").asText().split(":");
        int line = Integer.parseInt(ev[1]);
        String real = Files.readAllLines(e.spec.root.resolve("sample-project").resolve(ev[0]), StandardCharsets.UTF_8).get(line - 1);
        String code = cell(t1, "현행 코드");
        assertTrue(code, code.contains("▶ " + String.format("%4d", line) + "  " + real.replace("\t", "    ")));
        assertEquals(Doc.TBD, cell(t1, "바꿀 내용"));
        assertEquals(Doc.TBD, cell(t1, "지금 동작"));
        // 제외한 곳과 사유, 개선 의견이 그대로
        assertEquals(s.trace.path("excluded").size(), table(d, "excluded").rows.size());
        assertEquals(s.improve.path("suggestions").size(), table(d, "improve").rows.size());
        assertTrue(DocRenderer.markdown(d).contains("변경 대상 | " + s.trace.path("impacts").size() + "곳 (설계 작성 0곳)"));
        // 화면 대상에는 화면설계서의 주소·항목이 붙는다
        int i = 1;
        for (JsonNode im : s.trace.path("impacts")) {
            if ("SCREEN".equals(im.path("kind").asText())) {
                assertTrue(cell(table(d, "detail" + String.format("%02d", i)), "화면").contains(e.index().screens.get(im.path("target").asText()).url()));
            }
            i++;
        }
        // 모든 형식이 만들어진다 (PDF 는 브라우저가 필요해 ExportFormatsTest 에서 따로 본다)
        for (String f : DocRenderer.FORMATS) {
            if ("pdf".equals(f)) {
                continue;
            }
            assertTrue(DocRenderer.render(d, f).length > 0);
        }
    }

    @Test
    public void 범위_밖_대상과_없는_근거_빈_설계는_하나도_받지_않는다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        DesignStore store = new DesignStore(e.workDir);
        String t1 = s.trace.path("impacts").get(0).path("target").asText();
        String t2 = s.trace.path("impacts").get(1).path("target").asText();
        String ev = s.trace.path("impacts").get(0).path("evidence").asText();
        String path = ev.split(":")[0];
        DesignStore.Result r = store.importFrom(s, file("가상설계자",
                item("src/main/java/com/example/shop/order/OrderService.java", "분석에 없는 곳을 고친다"),
                item(t1, ""),
                item(t2, "근거가 틀림", path + ":99999", "없는/파일.java:1", "줄번호없음"),
                item(t2, "같은 대상 두 번")), e.spec, "2026-10-25 10:00:00");
        assertFalse(r.ok());
        String all = String.join("\n", r.errors());
        assertTrue(all, all.contains("OrderService.java — 영향 추적에 없는 대상입니다"));
        assertTrue(all, all.contains(t1 + " — 바꿀 내용(toBe)이 비어 있습니다"));
        assertTrue(all, all.contains("근거 줄이 파일에 없습니다: " + path + ":99999"));
        assertTrue(all, all.contains("근거 파일이 없습니다: 없는/파일.java"));
        assertTrue(all, all.contains("'경로:줄' 형식이어야 합니다"));
        // 오류 6건: 범위 밖 1 + 빈 설계 1 + 틀린 근거 3 + 같은 대상 두 번 1
        assertEquals(6, r.errors().size());
        // 하나라도 걸리면 전부 받지 않는다
        assertTrue(store.load(s.id).isEmpty());
        // 소스 폴더 밖을 가리키는 근거도 받지 않는다
        assertFalse(store.importFrom(s, file("가상설계자", item(t1, "밖을 가리킴", "../ripple-spec/project.yaml:1")), e.spec, "t").ok());
    }

    @Test
    public void 받은_설계는_그_대상에만_실리고_다시_올리면_바뀐다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        DesignStore store = new DesignStore(e.workDir);
        String t1 = s.trace.path("impacts").get(0).path("target").asText();
        String ev = s.trace.path("impacts").get(0).path("evidence").asText();
        DesignStore.Result r = store.importFrom(s, file("가상설계자", item(t1, "VIP 상수를 GOLD 다음에 추가한다", ev)), e.spec, "2026-10-25 10:00:00");
        assertTrue(String.valueOf(r.errors()), r.ok());
        assertEquals(1, r.accepted());
        assertEquals(s.trace.path("impacts").size(), r.total());
        Deliverables dv = new Deliverables(e.spec, e.index()).designs(store);
        Doc d = dv.build(s, Deliverables.DESIGN);
        Doc.Table one = table(d, "detail01");
        assertEquals("VIP 상수를 GOLD 다음에 추가한다", cell(one, "바꿀 내용"));
        assertEquals(ev, cell(one, "설계 근거"));
        assertEquals("가상설계자 · 2026-10-25 10:00:00", cell(one, "설계 작성"));
        assertEquals(Doc.TBD, cell(table(d, "detail02"), "바꿀 내용"));
        assertTrue(DocRenderer.markdown(d).contains("(설계 작성 1곳)"));
        // 같은 분석이면 같은 문서
        assertEquals(DocRenderer.markdown(d), DocRenderer.markdown(dv.build(s, Deliverables.DESIGN)));
        // 다시 올리면 그 대상만 새 것으로
        assertTrue(store.importFrom(s, file("다른설계자", item(t1, "고친 설계")), e.spec, "2026-10-26 09:00:00").ok());
        assertEquals("고친 설계", cell(table(dv.build(s, Deliverables.DESIGN), "detail01"), "바꿀 내용"));
        assertEquals(1, store.load(s.id).size());
    }

    @Test
    public void 인프라_변경은_운영_환경_설정_파일에서_현행을_읽는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-019", "test");
        Doc d = new Deliverables(e.spec, e.index()).build(s, Deliverables.DESIGN);
        String code = cell(table(d, "detail01"), "현행 코드");
        assertTrue(code, code.contains("▶"));
        assertEquals(s.trace.path("impacts").size(), table(d, "targets").rows.size());
    }
}
