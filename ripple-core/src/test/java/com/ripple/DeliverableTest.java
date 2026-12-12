package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.ripple.cli.Replayer;
import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.Doc;
import com.ripple.deliverable.DocRenderer;
import com.ripple.deliverable.Layout;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;

/** 산출물 초안 — CR 요구사항 정의서, 전환계획서, 테스트 시나리오. 세션 값만 옮기고, 모르는 칸은 남기는지 본다. */
public class DeliverableTest {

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

    private static List<String> column(Doc.Table t, String key) {
        int i = t.columnKeys.indexOf(key);
        assertTrue("열 없음: " + key, i >= 0);
        return t.rows.stream().map(r -> r.get(i)).toList();
    }

    private static Deliverables of(RippleEngine e) {
        return new Deliverables(e.spec, e.index());
    }

    @Test
    public void 요구사항_정의서는_기준선_원문을_그대로_옮기고_변경_후_문장은_지어내지_않는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Doc d = of(e).build(s, Deliverables.REQUIREMENTS);

        Doc.Table ch = table(d, "changes");
        assertEquals(Json.strings(s.artifacts, "requirements"), column(ch, "reqId"));
        // 현행 칸 = 요구사항 기준선 원문 그대로
        assertEquals(e.index().requirements.get("REQ-MBR-004").text(), column(ch, "current").get(0));
        // 변경(CHANGE) 판정 — 변경 후 문장은 고객 합의 사항이라 비워 둔다
        assertTrue(column(ch, "after").stream().allMatch(x -> x.endsWith(Doc.TBD)));
        // 범위 판정 때 낸 바꾼 문장은 그 요구사항에만 '제안'으로 붙고, 확인 필요 표시는 그대로 남는다
        var rw = ((com.fasterxml.jackson.databind.node.ObjectNode) s.scope).with("boundary").putObject("rewrite");
        String base = e.index().requirements.get("REQ-MBR-004").text();
        rw.put("before", base);
        rw.put("after", "회원 등급은 브론즈, 실버, 골드, VIP 4단계로 운영한다.");
        Doc.Table ch2 = table(of(e).build(s, Deliverables.REQUIREMENTS), "changes");
        assertEquals("제안(AI): 회원 등급은 브론즈, 실버, 골드, VIP 4단계로 운영한다.\n고객 합의 후 확정 " + Doc.TBD, column(ch2, "after").get(0));
        assertEquals(Doc.TBD, column(ch2, "after").get(1));
        rw.put("before", "기준선에 없는 문장");
        assertTrue(column(table(of(e).build(s, Deliverables.REQUIREMENTS), "changes"), "after").stream().allMatch(Doc.TBD::equals));
        // 판정 근거 인용은 세션 인용과 같고, 원문 대조 결과가 붙는다
        Doc.Table q = table(d, "quotes");
        assertEquals(s.scope.path("quotes").get(0).path("text").asText(), column(q, "quote").get(0));
        assertTrue(column(q, "match").stream().allMatch("기준선 원문과 일치"::equals));
        // 확인 요청 사항 = 의도 해석의 질문
        assertEquals(Json.strings(s.intent, "questions"), column(table(d, "questions"), "question"));
        assertTrue("사람이 채울 칸 수가 표지에 있어야 한다", d.meta.stream().anyMatch(m -> m[0].equals("사람이 채울 칸") && m[1].startsWith(d.countTbd() + "칸")));
    }

    @Test
    public void 신규_판정은_ID를_새로_받을_행이_생기고_범위_내_판정은_변경_없음으로_적는다() {
        RippleEngine e = TestSupport.engine();
        Session neu = Replayer.replay(e, "CR-005", "test");
        assertEquals("NEW", neu.scope.path("decision").asText());
        Doc.Table ch = table(of(e).build(neu, Deliverables.REQUIREMENTS), "changes");
        List<String> last = ch.rows.get(ch.rows.size() - 1);
        assertEquals("신규", last.get(ch.columnKeys.indexOf("kind")));
        assertEquals(Doc.TBD, last.get(ch.columnKeys.indexOf("reqId")));
        assertEquals(neu.cr.path("content").asText(), last.get(ch.columnKeys.indexOf("request")));

        Session in = Replayer.replay(e, "CR-016", "test");
        assertEquals("IN_SCOPE", in.scope.path("decision").asText());
        Doc.Table ch2 = table(of(e).build(in, Deliverables.REQUIREMENTS), "changes");
        assertFalse(ch2.rows.isEmpty());
        assertTrue(column(ch2, "after").stream().allMatch("변경 없음"::equals));
    }

    @Test
    public void 전환계획서는_일정과_서버_작업을_옮기고_담당과_되돌리기는_비워_둔다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-019", "test");
        Doc d = of(e).build(s, Deliverables.CUTOVER);

        Doc.Table sv = table(d, "servers");
        assertEquals(s.infra.path("servers").size(), sv.rows.size());
        assertEquals(s.infra.path("servers").get(0).path("id").asText(), column(sv, "server").get(0));
        int downtime = column(sv, "downtime").stream().mapToInt(Integer::parseInt).sum();
        assertEquals(10, downtime);
        String md = DocRenderer.markdown(d);
        assertTrue(md.contains("운영 서비스 중단 약 10분 (PRD-DB-01)"));
        assertTrue(md.contains(s.schedule.path("releaseMin").asText()));
        assertEquals(s.schedule.path("steps").size(), table(d, "steps").rows.size());
        // 작업 순서에는 운영 서버만, 분석 결과 순서대로
        List<String> tasks = column(table(d, "tasks"), "task");
        long prd = 0;
        for (var x : s.infra.path("servers")) {
            prd += "PRD".equals(x.path("env").asText()) ? 1 : 0;
        }
        assertEquals(prd + 3, tasks.size());
        assertTrue(tasks.get(0).contains("DB 포함"));
        // 사람이 정할 것은 지어내지 않는다
        assertTrue(column(table(d, "rollback"), "content").subList(0, 3).stream().allMatch(Doc.TBD::equals));
        assertTrue(column(table(d, "batches"), "action").stream().allMatch(Doc.TBD::equals));
        assertEquals(Json.strings(s.artifacts, "regressionTcs"), column(table(d, "postcheck"), "id"));
        assertTrue(column(table(d, "postcheck"), "result").stream().allMatch(Doc.AFTER::equals));
    }

    @Test
    public void 표_이름은_문서_안에서_겹치지_않는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-019", "test");
        for (String type : Deliverables.TYPES.keySet()) {
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (Doc.Section sec : of(e).build(s, type).sections) {
                for (Doc.Table t : sec.tables) {
                    assertTrue(type + " 표 이름 중복: " + t.key, seen.add(t.key));
                }
            }
        }
    }

    @Test
    public void 앱_변경의_전환계획서는_서버_작업이_없고_배포_한_줄로_적는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Doc d = of(e).build(s, Deliverables.CUTOVER);
        assertTrue(table(d, "servers").rows.isEmpty());
        assertEquals(s.trace.path("impacts").size(), table(d, "items").rows.size());
        String md = DocRenderer.markdown(d);
        assertTrue(md.contains("운영 배포 — 변경 항목 " + s.trace.path("impacts").size() + "건 반영"));
        assertTrue(md.contains("서버 작업 없음 (앱 배포만)"));
    }

    @Test
    public void 테스트_시나리오는_고칠_곳마다_단위_한_줄_회귀는_전부_결과는_비워_둔다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Doc d = of(e).build(s, Deliverables.TEST);
        Doc.Table un = table(d, "unit");
        assertEquals(s.trace.path("impacts").size(), un.rows.size());
        assertEquals(s.trace.path("impacts").get(0).path("change").asText(), column(un, "change").get(0));
        // 기대 결과 = 그 변경이 반영되는 것 (빈칸이 아니다)
        assertEquals("다음이 반영되어 원하는 값·화면이 나온다: " + s.trace.path("impacts").get(0).path("change").asText(), column(un, "expected").get(0));
        assertTrue(column(un, "expected").stream().noneMatch(Doc.TBD::equals));
        assertTrue(column(un, "result").stream().allMatch(Doc.AFTER::equals));
        assertEquals(Json.strings(s.artifacts, "tcs"), column(table(d, "modify"), "id"));
        Doc.Table rg = table(d, "regression");
        assertEquals(Json.strings(s.artifacts, "regressionTcs"), column(rg, "id"));
        assertEquals(e.index().testCases.get(column(rg, "id").get(0)).name(), column(rg, "name").get(0));
        assertEquals(s.context.path("incidents").size(), table(d, "incidents").rows.size());
        assertEquals(s.context.path("batches").size(), table(d, "batches").rows.size());
        assertTrue(d.countAfter() > 0);
    }

    @Test
    public void 같은_세션이면_몇_번을_만들어도_같은_문서가_나온다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-019", "test");
        for (String type : Deliverables.TYPES.keySet()) {
            assertEquals(type, DocRenderer.markdown(of(e).build(s, type)), DocRenderer.markdown(of(e).build(s, type)));
        }
    }

    @Test
    public void 담당자가_판정을_바꾸면_요구사항_정의서가_사람_판정을_따른다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        var body = Json.obj();
        body.put("status", "APPROVED");
        body.put("reviewer", "가상검토자");
        body.put("scopeDecision", "IN_SCOPE");
        body.put("scopeReason", "기준선 해석 재확인");
        Session r = e.review(s.id, body);
        Doc d = of(e).build(r, Deliverables.REQUIREMENTS);
        List<String> decision = column(table(d, "decision"), "content");
        assertTrue(decision.get(0), decision.get(0).startsWith("범위 내 (담당자 수정"));
        assertEquals("기준선 해석 재확인", decision.get(1));
        assertTrue(column(table(d, "changes"), "after").stream().allMatch("변경 없음"::equals));
        assertEquals("CR-001_CR요구사항정의서_확정.xlsx", Deliverables.fileName(r, Deliverables.REQUIREMENTS, "xlsx"));
    }

    @Test
    public void 끝나지_않은_분석과_모르는_종류_형식은_거절한다() {
        RippleEngine e = TestSupport.engine();
        Session running = e.start("CR-002", "test");
        expectError(() -> of(e).build(running, Deliverables.CUTOVER), "분석이 끝난");
        Session s = Replayer.replay(e, "CR-001", "test");
        expectError(() -> of(e).build(s, "report"), "모르는 산출물");
        expectError(() -> DocRenderer.render(of(e).build(s, Deliverables.TEST), "hwp"), "지원하지 않는 형식");
    }

    @Test
    public void 세_형식_모두_열리는_파일이고_내용이_같다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-019", "test");
        for (String type : Deliverables.TYPES.keySet()) {
            Doc d = of(e).build(s, type);
            String md = new String(DocRenderer.render(d, "md"), StandardCharsets.UTF_8);
            assertTrue(md.startsWith("# " + d.title + " — " + s.crId));
            Map<String, String> xlsx = unzip(DocRenderer.render(d, "xlsx"));
            // 표지 + 구역마다 시트 하나
            assertEquals(d.sections.size() + 1, xlsx.keySet().stream().filter(k -> k.startsWith("xl/worksheets/")).count());
            Map<String, String> docx = unzip(DocRenderer.render(d, "docx"));
            assertNotNull(docx.get("word/document.xml"));
            // 구역 제목과 표의 첫 칸이 세 형식에 모두 들어 있다
            for (Doc.Section sec : d.sections) {
                String title = xmlText(sec.title);
                assertTrue(md.contains("## " + sec.title));
                assertTrue(type + " docx " + sec.title, docx.get("word/document.xml").contains(title));
                assertTrue(type + " xlsx " + sec.title, String.join("", xlsx.values()).contains(title));
            }
        }
    }

    @Test
    public void 수식으로_읽힐_값과_특수문자가_들어가도_파일이_깨지지_않는다() throws Exception {
        Doc d = new Doc("test", "제목 <b> & \"따옴표\"");
        d.meta("항목", "=HYPERLINK(\"http://x\")");
        Doc.Section s = d.section("a", "구역 [1]: 이름/별칭?");
        s.text("줄1\n줄2 | 세로줄");
        s.table("t", "표").columns("k", "키", "v", "값").row("=1+1", "a<b>&c\u0001|d");
        Map<String, String> xlsx = unzip(DocRenderer.xlsx(d));
        assertTrue(String.join("", xlsx.values()).contains("&apos;=1+1") || String.join("", xlsx.values()).contains("'=1+1"));
        unzip(DocRenderer.docx(d));
        String md = DocRenderer.markdown(d);
        assertTrue(md.contains("\\|"));
        // 시트 이름에 못 쓰는 글자는 빠진다
        assertTrue(xlsx.get("xl/workbook.xml").contains("구역  1   이름 별칭"));
    }

    @Test
    public void 양식_설정으로_제목과_구역_순서_열을_바꿀_수_있고_없는_이름은_알려_준다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Doc d = of(e).build(s, Deliverables.TEST);
        int before = table(d, "unit").rows.size();
        Map<String, Object> test = new LinkedHashMap<>();
        test.put("title", "시험 계획서");
        test.put("sections", List.of(Map.of("key", "integration", "title", "가. 통합"), Map.of("key", "unit")));
        test.put("columns", Map.of("unit", List.of(Map.of("key", "target", "label", "대상 파일"), "change")));
        Layout.of(Map.of(Deliverables.TEST, test)).apply(d);
        assertEquals("시험 계획서", d.title);
        // 문서 이름만 바뀌고, 어떤 변경요청의 문서인지는 그대로 붙는다
        assertEquals("시험 계획서 — CR-001 " + s.cr.path("title").asText(), d.heading());
        assertEquals(List.of("integration", "unit"), d.sections.stream().map(x -> x.key).toList());
        assertEquals("가. 통합", d.sections.get(0).title);
        Doc.Table un = table(d, "unit");
        assertEquals(List.of("대상 파일", "변경 내용"), un.headers);
        assertEquals(before, un.rows.size());
        assertEquals(2, un.rows.get(0).size());
        assertEquals(s.trace.path("impacts").get(0).path("target").asText(), un.rows.get(0).get(0));

        Doc d2 = of(e).build(s, Deliverables.TEST);
        expectError(() -> Layout.of(Map.of(Deliverables.TEST, Map.of("sections", List.of(Map.of("key", "없는구역"))))).apply(d2), "없는 구역");
        expectError(() -> Layout.of(Map.of(Deliverables.TEST, Map.of("columns", Map.of("unit", List.of("없는열"))))).apply(d2), "없는 열");
        // describe 가 적어 준 설정은 그대로 다시 읽을 수 있는 키만 담는다
        String desc = Layout.describe(of(e).build(s, Deliverables.CUTOVER));
        assertTrue(desc.startsWith("cutover:"));
        assertTrue(desc.contains("- {key: rollback,"));
    }

    @Test
    public void 양식_예시를_그대로_적용하면_기본_양식과_같은_문서가_나온다() throws Exception {
        RippleEngine e = TestSupport.engine();
        for (String cr : List.of("CR-001", "CR-019")) {
            Session s = Replayer.replay(e, cr, "test");
            for (String type : Deliverables.TYPES.keySet()) {
                Doc base = of(e).build(s, type);
                java.nio.file.Path f = java.nio.file.Files.createTempFile("layout", ".yaml");
                java.nio.file.Files.writeString(f, Layout.describe(base), StandardCharsets.UTF_8);
                Doc again = of(e).build(s, type);
                Layout.of(com.ripple.util.Yaml.read(f)).apply(again);
                assertEquals(cr + " " + type, DocRenderer.markdown(base), DocRenderer.markdown(again));
            }
        }
    }

    private static String xmlText(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** zip 을 풀고, 안의 XML 이 모두 문법에 맞는지 확인한다. */
    private static Map<String, String> unzip(byte[] bytes) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry en = zip.getNextEntry(); en != null; en = zip.getNextEntry()) {
                byte[] b = zip.readAllBytes();
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(b));
                out.put(en.getName(), new String(b, StandardCharsets.UTF_8));
            }
        }
        assertFalse(out.isEmpty());
        return out;
    }

    private static void expectError(Runnable r, String part) {
        try {
            r.run();
            fail("오류가 나야 한다: " + part);
        } catch (RuntimeException ex) {
            assertTrue(ex.getMessage(), ex.getMessage().contains(part));
        }
    }
}
