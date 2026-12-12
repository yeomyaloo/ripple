package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ripple.cli.Replayer;
import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.Doc;
import com.ripple.deliverable.DocRenderer;
import com.ripple.deliverable.Layout;
import com.ripple.deliverable.TemplateReader;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.ingest.DocParser;
import com.ripple.ingest.Extracted;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Test;

/** 회사 양식 파일 → 양식 설정 초안. 가상 양식(워드·엑셀)을 만들어 읽히고, 나온 설정을 실제 산출물에 입혀 본다. */
public class TemplateReaderTest {

    /** 가상 회사 양식 — 리플 기본 양식과 제목·열 이름·순서가 다르고, 리플에 없는 구역(결재)이 있다. */
    private static Doc companyCutoverTemplate() {
        Doc d = new Doc("template", "전환 계획서");
        d.section("a", "1. 개요").table("t", "").columns("k", "항목", "v", "내용").row("사업명", "…");
        d.section("b", "2. 전환 일정").table("t", "").columns("a", "단계", "b", "산정 근거", "c", "빠르면", "d", "늦으면").row("…", "…", "…", "…");
        d.section("c", "3. 전환 대상").table("t", "").columns("a", "No", "b", "구분", "c", "대상", "d", "변경 내용", "e", "결재").row("1", "…", "…", "…", "…");
        d.section("d", "4. 수행 절차").table("t", "").columns("a", "순번", "b", "작업 내용", "c", "담당자", "d", "예정 시간", "e", "확인 방법")
                .row("1", "…", "…", "…", "…");
        d.section("e", "5. 비상 계획 (롤백)").table("t", "").columns("k", "항목", "v", "내용").row("판단 기준", "…");
        d.section("f", "6. 결재").table("t", "").columns("a", "작성", "b", "검토", "c", "승인").row("…", "…", "…");
        return d;
    }

    private static String suggest(RippleEngine e, String fileName, byte[] file) {
        Extracted x = DocParser.parse(fileName, file);
        assertTrue(x.status + " " + x.statusDetail, x.status.usable());
        return TemplateReader.suggest(fileName, TemplateReader.outline(x), new Deliverables(e.spec, e.index()).skeleton(Deliverables.CUTOVER));
    }

    @Test
    public void 워드_양식의_구역과_열을_리플_것과_잇고_못_이은_것은_주석으로_남긴다() throws Exception {
        RippleEngine e = TestSupport.engine();
        String yaml = suggest(e, "전환계획서_양식.docx", DocRenderer.docx(companyCutoverTemplate()));
        // 구역: 양식의 제목을 그대로 쓰고 리플 구역 키에 잇는다
        assertTrue(yaml, yaml.contains("- {key: schedule, title: \"2. 전환 일정\"}"));
        assertTrue(yaml, yaml.contains("- {key: targets, title: \"3. 전환 대상\"}"));
        assertTrue(yaml, yaml.contains("- {key: procedure, title: \"4. 수행 절차\"}"));
        assertTrue(yaml, yaml.contains("- {key: rollback, title: \"5. 비상 계획 (롤백)\"}"));
        // 리플에 없는 구역·열은 지어내지 않고 알려 준다
        assertTrue(yaml, yaml.contains("#   - 6. 결재"));
        assertTrue(yaml, yaml.contains("의 열 '결재' — 리플 표 items 에 맞는 열 없음"));
        assertTrue(yaml, yaml.contains("#   - {key: contacts}"));
        // 이 양식에는 캡처 칸이 없다 → 캡처를 요구하지 않는다
        assertTrue(yaml, yaml.contains("양식에 화면 캡처 칸이 없어 캡처를 요구하지 않습니다"));
        Doc withCapture = companyCutoverTemplate();
        withCapture.section("g", "7. 시험 결과").table("t", "").columns("a", "시험 번호", "b", "결과", "c", "화면 캡처").row("…", "…", "…");
        String y2 = suggest(e, "양식.docx", DocRenderer.docx(withCapture));
        assertTrue(y2, y2.contains("  capture: required"));
        assertTrue(com.ripple.deliverable.Layout.of(java.util.Map.of("cutover", java.util.Map.of())).captureRequired() == false);
        // 열: 양식 순서와 양식 머리글로
        int a = yaml.indexOf("- {key: task, label: \"작업 내용\"}");
        int b = yaml.indexOf("- {key: owner, label: \"담당자\"}");
        int c = yaml.indexOf("- {key: time, label: \"예정 시간\"}");
        assertTrue(yaml, a > 0 && a < b && b < c);
        assertTrue(yaml, yaml.contains("- {key: seq, label: \"No\"}"));

        // 나온 초안을 그대로 설정으로 쓰면 실제 산출물이 양식 모양이 된다
        Path f = Files.createTempFile("layout", ".yaml");
        Files.writeString(f, yaml, StandardCharsets.UTF_8);
        Session s = Replayer.replay(e, "CR-019", "test");
        Doc real = new Deliverables(e.spec, e.index()).build(s, Deliverables.CUTOVER);
        Layout.of(com.ripple.util.Yaml.read(f)).apply(real);
        assertEquals(List.of("schedule", "targets", "procedure", "rollback"), real.sections.stream().map(x -> x.key).toList());
        assertEquals("2. 전환 일정", real.sections.get(0).title);
        Doc.Table steps = real.sections.get(0).tables.stream().filter(t -> t.key.equals("steps")).findFirst().orElseThrow();
        assertEquals(List.of("단계", "산정 근거", "빠르면", "늦으면"), steps.headers);
        assertEquals(s.schedule.path("steps").size(), steps.rows.size());
    }

    @Test
    public void 엑셀_양식은_시트를_구역으로_읽는다() {
        RippleEngine e = TestSupport.engine();
        String yaml = suggest(e, "전환계획서_양식.xlsx", DocRenderer.xlsx(companyCutoverTemplate()));
        assertTrue(yaml, yaml.contains("key: schedule, title: \"2. 전환 일정\""));
        assertTrue(yaml, yaml.contains("key: procedure, title: \"4. 수행 절차\""));
    }

    @Test
    public void 같은_양식이면_같은_초안이_나오고_이을_것이_없으면_그렇게_적는다() {
        RippleEngine e = TestSupport.engine();
        byte[] file = DocRenderer.docx(companyCutoverTemplate());
        assertEquals(suggest(e, "a.docx", file), suggest(e, "a.docx", file));
        Doc other = new Doc("template", "회의록");
        other.section("a", "참석자").text("가상");
        other.section("b", "안건").text("가상");
        String yaml = suggest(e, "회의록.docx", DocRenderer.docx(other));
        assertTrue(yaml, yaml.contains("구역 2개 중 0개"));
        assertTrue(yaml, yaml.contains("이은 구역이 없습니다"));
    }

    @Test
    public void 뼈대는_실제_문서와_구역_표_열이_같다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-019", "test");
        Deliverables dv = new Deliverables(e.spec, e.index());
        for (String type : Deliverables.TYPES.keySet()) {
            if (type.equals(Deliverables.DESIGN)) {
                continue;   // 분석설계서는 변경 대상마다 표가 하나씩 생겨, 대상이 없는 뼈대와 표 수가 다르다
            }
            assertEquals(type, Layout.describe(dv.build(s, type)), Layout.describe(dv.skeleton(type)));
        }
    }
}
