package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ripple.cli.Replayer;
import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.Doc;
import com.ripple.deliverable.DocRenderer;
import com.ripple.deliverable.TemplateFiller;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.ingest.DocParser;
import com.ripple.ingest.Extracted;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;

/** 회사 워드 양식에 직접 채우기 — 표는 머리글로, 항목 칸은 이름으로, 표시는 {{이름}} 으로. 못 맞춘 것은 손대지 않는다. */
public class TemplateFillerTest {

    /** 가상 회사 양식 — 표지(이름·빈 칸), 리플과 이름·순서가 다른 표, 리플에 없는 결재란, {{표시}} 문단 */
    private static byte[] template() {
        Doc d = new Doc("template", "전환 계획서");
        Doc.Section cover = d.section("a", "문서 정보");
        cover.text("이 문서는 {{제목}} 의 전환 계획입니다. 담당 부서: {{없는이름}}");
        cover.table("t", "").columns("k", "프로젝트", "v", "…").row("변경요청 번호", "…").row("희망 완료일", "…").row("작성 부서", "가상운영팀");
        d.section("b", "2. 전환 일정").table("t", "").columns("a", "단계", "b", "산정 근거", "c", "빠르면", "d", "늦으면", "e", "결재")
                .row("…", "…", "…", "…", "…").row("…", "…", "…", "…", "…");
        d.section("c", "3. 서버 작업").table("t", "").columns("a", "순서", "b", "서버", "c", "작업 방식", "d", "서비스 중단(분)").row("…", "…", "…", "…");
        d.section("d", "9. 결재").table("t", "").columns("a", "작성", "b", "검토", "c", "승인").row("…", "…", "…");
        return DocRenderer.docx(d);
    }

    private static Map<String, String> unzip(byte[] bytes) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry en = zip.getNextEntry(); en != null; en = zip.getNextEntry()) {
                byte[] b = zip.readAllBytes();
                if (en.getName().endsWith(".xml") || en.getName().endsWith(".rels")) {
                    DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(b));
                }
                out.put(en.getName(), new String(b, StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    @Test
    public void 표는_머리글로_맞춰_행을_채우고_항목_칸과_표시를_바꾸며_못_맞춘_것은_그대로_둔다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-019", "test");
        Doc d = new Deliverables(e.spec, e.index()).build(s, Deliverables.CUTOVER);
        TemplateFiller.Result r = TemplateFiller.fill(template(), d);
        TemplateFiller.Report rep = r.report();
        String report = rep.text();

        // 일정 표와 서버 표를 리플 표로 채웠다
        assertEquals(report, 2, rep.tables.size());
        assertTrue(report, rep.tables.get(0).contains("← 리플 steps (" + s.schedule.path("steps").size() + "행)"));
        assertTrue(report, rep.tables.get(1).contains("← 리플 servers (" + s.infra.path("servers").size() + "행)"));
        // 리플에 없는 열·표·표시는 지어내지 않고 알려 준다
        assertTrue(report, rep.unmappedColumns.stream().anyMatch(x -> x.endsWith("의 열 '결재'")));
        assertTrue(report, rep.untouched.stream().anyMatch(x -> x.contains("9. 결재")));
        assertEquals(java.util.List.of("{{없는이름}}"), rep.unknownMarks);
        assertEquals(java.util.List.of("{{제목}}"), rep.marks);
        // 항목 칸: 빈 칸만 채우고, 이미 적힌 값은 건드리지 않는다
        assertTrue(report, rep.labels.contains("변경요청 번호") && rep.labels.contains("희망 완료일"));
        assertFalse(rep.labels.contains("작성 부서"));

        // 결과 파일을 리플의 문서 읽기로 다시 읽어 내용 확인
        Extracted x = DocParser.parse("filled.docx", r.docx());
        assertTrue(x.status.usable());
        String all = String.join("\n", x.lines.stream().map(Extracted.Line::text).toList());
        for (var st : s.schedule.path("steps")) {
            assertTrue(st.path("name").asText(), all.contains(st.path("name").asText()));
        }
        for (var sv : s.infra.path("servers")) {
            assertTrue(sv.path("id").asText(), all.contains(sv.path("id").asText()));
        }
        assertTrue(all, all.contains("CR-019"));
        assertTrue(all, all.contains(s.cr.path("desiredDate").asText()));
        assertTrue(all, all.contains("가상운영팀"));
        assertTrue(all, all.contains("이 문서는 " + s.cr.path("title").asText() + " 의 전환 계획입니다. 담당 부서: {{없는이름}}"));
        // 양식의 제목·결재란은 그대로
        assertTrue(all.contains("9. 결재") && all.contains("작성") && all.contains("승인"));
        // 워드 파일로서 깨지지 않았다 — 원래 양식의 부품이 그대로 있고 XML 이 맞다
        Map<String, String> before = unzip(template());
        Map<String, String> after = unzip(r.docx());
        assertEquals(before.keySet(), after.keySet());
        assertEquals(before.get("word/styles.xml"), after.get("word/styles.xml"));
        // 같은 양식·같은 분석이면 같은 내용
        assertEquals(after.get("word/document.xml"), unzip(TemplateFiller.fill(template(), d).docx()).get("word/document.xml"));
    }

    @Test
    public void 행이_모자라면_늘리고_남으면_지운다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-019", "test");
        Doc d = new Deliverables(e.spec, e.index()).build(s, Deliverables.CUTOVER);
        String xml = unzip(TemplateFiller.fill(template(), d).docx()).get("word/document.xml");
        // 표 4개: 표지(4줄) + 일정(머리글 + 단계 수) + 서버(머리글 + 서버 수) + 결재(2줄)
        int rows = xml.split("<w:tr>|<w:tr ", -1).length - 1;
        assertEquals(4 + 1 + s.schedule.path("steps").size() + 1 + s.infra.path("servers").size() + 2, rows);
    }

    @Test
    public void 워드_양식이_아니면_이유를_말하고_맞는_것이_없으면_그대로_돌려준다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Doc d = new Deliverables(e.spec, e.index()).build(s, Deliverables.TEST);
        try {
            TemplateFiller.fill(DocRenderer.xlsx(d), d);
            org.junit.Assert.fail("엑셀은 받지 않아야 한다");
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("워드 양식(docx)이 아닙니다"));
        }
        Doc other = new Doc("template", "회의록");
        other.section("a", "참석자").table("t", "").columns("a", "이름", "b", "소속", "c", "서명").row("…", "…", "…");
        TemplateFiller.Result r = TemplateFiller.fill(DocRenderer.docx(other), d);
        assertTrue(r.report().tables.isEmpty());
        assertEquals(1, r.report().untouched.size());
        assertTrue(DocParser.parse("x.docx", r.docx()).status.usable());
    }
}
