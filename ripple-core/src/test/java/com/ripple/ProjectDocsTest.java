package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.deliverable.Catalog;
import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.DesignStore;
import com.ripple.deliverable.Doc;
import com.ripple.deliverable.DocRenderer;
import com.ripple.deliverable.EvidenceStore;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.Test;

/** 나머지 산출물 10종 — 기록에 있는 것만 옮기고, 없는 것은 '미작성·미수행'이나 표시로 남긴다. */
public class ProjectDocsTest {
    private static final List<String> MORE = List.of("rtm", "programs", "codeReview", "deploy", "dataMigration", "goLive", "manual", "completion",
            "progress", "issues");

    private static Deliverables of(RippleEngine e) {
        return new Deliverables(e.spec, e.index(), new EvidenceStore(e.workDir)).designs(new DesignStore(e.workDir));
    }

    private static Doc.Table table(Doc d, String key) {
        for (Doc.Section sec : d.sections) {
            for (Doc.Table t : sec.tables) {
                if (t.key.equals(key)) {
                    return t;
                }
            }
        }
        throw new AssertionError("표 없음: " + key);
    }

    private static List<String> column(Doc.Table t, String key) {
        int i = t.columnKeys.indexOf(key);
        List<String> out = new ArrayList<>();
        t.rows.forEach(r -> out.add(r.get(i)));
        return out;
    }

    private static void writeCase(RippleEngine e, Session s, String id, String covers, String verdict) throws Exception {
        Path run = Catalog.kitDir(e, s).resolve("run");
        Files.createDirectories(run.resolve("cases"));
        Files.createDirectories(run.resolve("evidence"));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB), "png", bos);
        Files.write(run.resolve("evidence/a.png"), bos.toByteArray());
        ObjectNode c = Json.obj();
        c.put("id", id);
        c.put("kind", "단위");
        c.put("name", id + " 시험");
        c.putArray("covers").add(covers);
        c.put("requirementId", "");
        c.put("screen", "");
        c.put("by", "가상시험자");
        c.put("at", "2026-11-02 10:30");
        ArrayNode steps = c.putArray("steps");
        ObjectNode st = steps.addObject();
        st.put("no", 1);
        st.put("action", "조작");
        st.put("input", "값");
        st.put("expected", "기대");
        st.put("actual", "실제");
        st.put("verdict", verdict);
        ObjectNode cap = st.putObject("captures");
        cap.put("screen", "evidence/a.png");
        cap.put("request", "");
        cap.put("response", "");
        c.put("verdict", verdict);
        c.put("defectId", "");
        c.put("note", "");
        Files.writeString(run.resolve("cases/" + id + ".json"), Json.pretty(c), StandardCharsets.UTF_8);
    }

    @Test
    public void 열_종이_모두_만들어지고_종류_목록에_있다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        assertTrue(Deliverables.TYPES.keySet().containsAll(MORE));
        for (String type : MORE) {
            Doc d = of(e).build(s, type);
            assertFalse(type, d.sections.isEmpty());
            assertTrue(type, DocRenderer.render(d, "docx").length > 1000);
            assertFalse(type + " 파일 이름에 경로 글자", Deliverables.fileName(s, type, "docx").matches(".*[\\\\/:*?\"<>|].*"));
        }
    }

    @Test
    public void 설계와_시험이_없으면_추적표가_미작성_미수행으로_적는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        int n = s.trace.path("impacts").size();
        Doc d = of(e).build(s, "rtm");
        assertEquals(n, table(d, "trace").rows.size());
        assertTrue(column(table(d, "trace"), "designed").stream().allMatch("미작성"::equals));
        assertTrue(column(table(d, "trace"), "cases").stream().allMatch("미수행"::equals));
        assertTrue(column(table(d, "trace"), "result").stream().allMatch(Doc.AFTER::equals));
        // 빠진 연결을 숫자로 센다 — 감추지 않는다
        assertEquals(List.of(String.valueOf(n), String.valueOf(n), "0"), column(table(d, "gaps"), "count"));
        // 요구사항 칸이 비지 않는다 — 기준선 추적표에서 찾거나 변경요청 전체에 잇는다
        assertTrue(column(table(d, "trace"), "reqId").stream().noneMatch(String::isBlank));
    }

    @Test
    public void 올린_설계와_시험_기록이_추적표_보고서_이슈에_그대로_나온다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        int n = s.trace.path("impacts").size();
        String first = s.trace.path("impacts").get(0).path("target").asText();
        Path design = Files.createTempFile("design", ".json");
        Files.writeString(design, "{\"by\":\"가상설계자\",\"items\":[{\"target\":\"" + first + "\",\"toBe\":\"이렇게 바꾼다\"}]}", StandardCharsets.UTF_8);
        assertTrue(new DesignStore(e.workDir).importFrom(s, design, e.spec, "2026-11-01 10:00:00").ok());
        writeCase(e, s, "TC-UT-001", "UT-01", "PASS");
        writeCase(e, s, "TC-UT-002", "UT-02", "FAIL");

        Doc rtm = of(e).build(s, "rtm");
        assertEquals("작성", column(table(rtm, "trace"), "designed").get(0));
        assertEquals("TC-UT-001 (성공)", column(table(rtm, "trace"), "cases").get(0));
        assertEquals("성공", column(table(rtm, "trace"), "result").get(0));
        assertEquals("실패", column(table(rtm, "trace"), "result").get(1));
        assertEquals(List.of(String.valueOf(n - 1), String.valueOf(n - 2), "1"), column(table(rtm, "gaps"), "count"));

        // 코드 리뷰 결과서는 올린 설계를 옮기고, 리뷰 결과는 비워 둔다
        Doc cr = of(e).build(s, "codeReview");
        assertEquals("이렇게 바꾼다", column(table(cr, "items"), "design").get(0));
        assertEquals("설계 미작성", column(table(cr, "items"), "design").get(1));
        assertTrue(column(table(cr, "items"), "finding").stream().allMatch(Doc.AFTER::equals));

        // 실패한 시험은 이슈와 남은 일에 나온다
        Doc is = of(e).build(s, "issues");
        assertTrue(column(table(is, "issues"), "kind").contains("시험 실패"));
        Doc pg = of(e).build(s, "progress");
        assertTrue(String.join("|", column(table(pg, "next"), "item")).contains("TC-UT-002"));
        assertTrue(String.join("|", column(table(pg, "status"), "detail")).contains("테스트케이스 2건"));

        // 완료 보고서: 계획은 분석, 실적은 기록 — 기록이 없는 실적은 일이 끝난 뒤 적는다
        Doc cp = of(e).build(s, "completion");
        List<String> actual = column(table(cp, "work"), "actual");
        assertEquals(Doc.AFTER, actual.get(0));
        assertEquals("1곳 작성", actual.get(1));
        assertTrue(actual.get(2).contains("성공 1") && actual.get(2).contains("실패 1"));

        // 가동보고서의 실제 값은 리플이 채우지 않는다
        Doc gl = of(e).build(s, "goLive");
        assertTrue(column(table(gl, "summary"), "actual").stream().allMatch(Doc.AFTER::equals));
        assertEquals(2, table(gl, "tests").rows.size());
    }

    @Test
    public void 검사에_걸린_시험_기록은_싣지_않고_그렇다고_적는다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        writeCase(e, s, "TC-UT-001", "UT-99", "PASS");   // 분석에 없는 시험 항목
        Doc d = of(e).build(s, "deploy");
        String status = String.join("|", column(table(d, "checklist"), "status"));
        assertTrue(status, status.contains("검사에 걸려 싣지 않았습니다"));
        assertTrue(table(of(e).build(s, "goLive"), "tests").rows.isEmpty());
        assertTrue(column(table(of(e).build(s, "issues"), "issues"), "kind").contains("시험 기록 오류"));
    }

    @Test
    public void 테이블_변경이_없으면_데이터_전환_대상이_없다고_적는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        boolean db = false;
        for (JsonNode im : s.trace.path("impacts")) {
            db |= List.of("TABLE", "SQL").contains(im.path("kind").asText());
        }
        Doc d = of(e).build(s, "dataMigration");
        assertEquals(db, !table(d, "targets").rows.isEmpty());
        assertEquals(table(d, "targets").rows.size(), table(d, "result").rows.size());
        if (!db) {
            assertTrue(column(table(d, "rollback"), "content").stream().allMatch("해당 없음"::equals));
        }
    }

    @Test
    public void 산출물_탭에_못_만드는_것이_남지_않는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        List<String> none = new ArrayList<>();
        List<String> ready = new ArrayList<>();
        for (JsonNode st : Catalog.build(e, s).path("stages")) {
            for (JsonNode it : st.path("items")) {
                (it.path("state").asText().equals("none") ? none : it.path("state").asText().equals("ready") ? ready : new ArrayList<String>()).add(it.path("name").asText());
            }
        }
        assertTrue(none.toString(), none.isEmpty());
        assertTrue(ready.toString(), ready.containsAll(List.of("요구사항 추적표", "가동보고서", "완료 보고서", "이슈·리스크 관리대장")));
    }
}
