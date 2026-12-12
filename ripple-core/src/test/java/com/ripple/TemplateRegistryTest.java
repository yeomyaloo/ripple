package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.Doc;
import com.ripple.deliverable.DocRenderer;
import com.ripple.deliverable.TemplateReader;
import com.ripple.deliverable.TemplateRegistry;
import com.ripple.engine.RippleEngine;
import com.ripple.ingest.Extracted;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Test;

/** 프로젝트에 양식 등록 — 어느 산출물의 양식인지 맞춰 보고, 프로젝트 폴더에 기억한다. */
public class TemplateRegistryTest {

    private static Path write(String name, Doc d) throws Exception {
        Path dir = Files.createTempDirectory("tpl");
        Path p = dir.resolve(name);
        Files.write(p, DocRenderer.docx(d));
        return p;
    }

    private static Doc cutoverTemplate() {
        Doc d = new Doc("template", "전환 계획서");
        d.section("b", "1. 전환 일정").table("t", "").columns("a", "단계", "b", "빠르면", "c", "늦으면", "d", "산정 근거").row("…", "…", "…", "…");
        d.section("c", "2. 서버별 작업").table("t", "").columns("a", "순서", "b", "서버", "c", "작업 방식", "d", "서비스 중단(분)").row("…", "…", "…", "…");
        d.section("d", "3. 수행 절차").table("t", "").columns("a", "순번", "b", "작업 내용", "c", "담당자", "d", "예정 시간").row("…", "…", "…", "…");
        return d;
    }

    private static Doc resultTemplate() {
        Doc d = new Doc("template", "단위 테스트 결과서");
        d.section("a", "1. 단위 테스트").table("t", "").columns("a", "번호", "b", "대상", "c", "변경 내용", "d", "수행일", "e", "결과").row("…", "…", "…", "…", "…");
        d.section("b", "2. 화면 캡처 (증적)").table("t", "").columns("a", "시험 번호", "b", "결과", "c", "수행일", "d", "캡처 파일").row("…", "…", "…", "…");
        return d;
    }

    @Test
    public void 양식이_어느_산출물_것인지_이름과_구역으로_맞춘다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Deliverables dv = new Deliverables(e.spec, e.index());
        // 파일 이름이 산출물 이름과 맞는 경우
        Path a = write("전환계획서_양식.docx", cutoverTemplate());
        List<TemplateRegistry.Guess> g1 = TemplateRegistry.guess(a.getFileName().toString(), TemplateRegistry.read(a), dv);
        assertEquals(Deliverables.CUTOVER, g1.get(0).type());
        assertTrue(g1.get(0).nameMatch());
        assertTrue(TemplateRegistry.confident(g1));
        // 파일 이름으로는 알 수 없어도 구역과 표로 맞춘다
        Doc noTitle = cutoverTemplate();
        noTitle.title = "양식 3";
        Path b = write("form-03.docx", noTitle);
        List<TemplateRegistry.Guess> g2 = TemplateRegistry.guess("form-03.docx", TemplateRegistry.read(b), dv);
        assertEquals(Deliverables.CUTOVER, g2.get(0).type());
        assertFalse(g2.get(0).nameMatch());
        assertTrue(g2.get(0).sections() >= 2);
        assertTrue(TemplateRegistry.confident(g2));
        // 테스트 결과서는 시나리오와 구역이 겹치지만 이름으로 가른다
        Path c = write("단위테스트결과서_양식.docx", resultTemplate());
        List<TemplateRegistry.Guess> g3 = TemplateRegistry.guess(c.getFileName().toString(), TemplateRegistry.read(c), dv);
        assertEquals(Deliverables.TEST_RESULT, g3.get(0).type());
        // 리플 산출물과 상관없는 문서는 뚜렷하지 않다고 본다 — 등록하지 않고 사람에게 묻는다
        Doc other = new Doc("template", "회의록");
        other.section("a", "참석자").text("가상");
        Path o = write("회의록.docx", other);
        assertFalse(TemplateRegistry.confident(TemplateRegistry.guess("회의록.docx", TemplateRegistry.read(o), dv)));
    }

    @Test
    public void 등록하면_프로젝트_폴더에_기억하고_캡처_칸이_있으면_캡처를_요구한다() throws Exception {
        Path root = Files.createTempDirectory("project");
        assertNull(TemplateRegistry.load(root).fileFor(Deliverables.CUTOVER));
        assertFalse(com.ripple.deliverable.Layout.load(root).captureRequired());

        Path a = write("전환계획서_양식.docx", cutoverTemplate());
        TemplateRegistry reg = TemplateRegistry.register(root, Deliverables.CUTOVER, a, false);
        Path stored = reg.fileFor(Deliverables.CUTOVER);
        assertNotNull(stored);
        assertTrue(stored.startsWith(root));
        assertEquals(Files.size(a), Files.size(stored));
        // 다른 프로젝트 폴더에는 영향이 없다
        assertNull(TemplateRegistry.load(Files.createTempDirectory("other")).fileFor(Deliverables.CUTOVER));

        Path c = write("단위테스트결과서_양식.docx", resultTemplate());
        Extracted x = TemplateRegistry.read(c);
        assertTrue(TemplateReader.wantsCapture(TemplateReader.outline(x)));
        assertFalse(TemplateReader.wantsCapture(TemplateReader.outline(TemplateRegistry.read(a))));
        TemplateRegistry.register(root, Deliverables.TEST_RESULT, c, true);
        // 다시 읽어도 둘 다 남아 있고, 이 프로젝트는 캡처를 요구하게 된다
        TemplateRegistry again = TemplateRegistry.load(root);
        assertEquals(2, again.entries().size());
        assertNotNull(again.fileFor(Deliverables.CUTOVER));
        assertTrue(again.captureRequired(Deliverables.TEST_RESULT));
        assertTrue(com.ripple.deliverable.Layout.load(root).captureRequired());
        // 같은 종류를 다시 등록하면 바뀐다
        Path a2 = write("전환계획서_v2.docx", cutoverTemplate());
        assertTrue(TemplateRegistry.register(root, Deliverables.CUTOVER, a2, false).fileFor(Deliverables.CUTOVER).getFileName().toString().contains("v2"));
        assertEquals(2, TemplateRegistry.load(root).entries().size());
        // 워드·엑셀이 아닌 파일, 모르는 종류는 받지 않는다
        try {
            TemplateRegistry.register(root, Deliverables.CUTOVER, Files.createTempFile("x", ".pdf"), false);
            org.junit.Assert.fail();
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("워드(.docx)·엑셀(.xlsx)"));
        }
        // 엑셀 양식은 파일에 직접 채우지 않는다 — 구역·열 구성과 함께 등록하고, 그 구성으로 문서를 만든다
        Path xl = Files.createTempFile("x", ".xlsx");
        try {
            TemplateRegistry.register(root, Deliverables.TEST, xl, false);
            org.junit.Assert.fail();
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("구역·열 구성"));
        }
        TemplateRegistry xr = TemplateRegistry.register(root, Deliverables.TEST, xl, "시험시나리오.xlsx", false, "test:\n  title: \"우리 회사 시험 시나리오\"\n");
        assertEquals(null, xr.fileFor(Deliverables.TEST));
        assertNotNull(xr.layoutFor(Deliverables.TEST));
        com.ripple.deliverable.Doc td = new com.ripple.deliverable.Doc(Deliverables.TEST, "테스트 시나리오");
        com.ripple.deliverable.Layout.load(root).apply(td);
        assertEquals("우리 회사 시험 시나리오", td.title);
        try {
            TemplateRegistry.register(root, "report", a, false);
            org.junit.Assert.fail();
        } catch (IllegalArgumentException ex) {
            assertTrue(ex.getMessage().contains("모르는 산출물"));
        }
    }
}
