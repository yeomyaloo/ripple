package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.RippleEngine;
import com.ripple.index.ArtifactIndex;
import com.ripple.index.BaselineArtifacts;
import com.ripple.spec.ProjectSetup;
import com.ripple.spec.Spec;
import com.ripple.util.Xlsx;
import com.ripple.util.XlsxWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** 기준 산출물 올리기 — 열 이름으로 맞춰 읽고, 못 맞추면 받지 않는다. 내용은 만들어 내지 않는다. */
public class BaselineArtifactsTest {

    private static Spec project() throws Exception {
        Path src = Files.createTempDirectory("base-src");
        Files.createDirectories(src.resolve("src/main/java/shop"));
        Files.writeString(src.resolve("src/main/java/shop/MemberService.java"), "package shop;\npublic class MemberService {\n}\n");
        Files.createDirectories(src.resolve("src/main/resources/templates/member"));
        Files.writeString(src.resolve("src/main/resources/templates/member/list.html"), "<html></html>\n");
        Path root = Files.createTempDirectory("base-root").resolve("p");
        ProjectSetup.create(root, "기준 산출물 시험", src.toString(), null, TestSupport.engine().spec.root.resolve("ripple-spec"));
        return new Spec(root);
    }

    private static byte[] xlsx(Object[]... rows) {
        XlsxWriter w = new XlsxWriter();
        XlsxWriter.Sheet s = w.sheet("시트");
        for (Object[] r : rows) {
            s.row(r);
        }
        return w.toBytes();
    }

    private static List<String> texts(JsonNode arr) {
        List<String> out = new ArrayList<>();
        arr.forEach(n -> out.add(n.isTextual() ? n.asText() : n.toString()));
        return out;
    }

    @Test
    public void 열_순서와_이름이_달라도_머리글로_맞춰_리플이_읽는_순서로_둔다() throws Exception {
        Spec spec = project();
        // 제목·결재란이 위에 있고, 열 순서가 다르고, 열 이름도 회사 양식 이름
        byte[] data = xlsx(
                new Object[] {"요구사항 정의서", null, null, null, null},
                new Object[] {"작성", "검토", "승인", null, null},
                new Object[] {null, null, null, null, null},
                new Object[] {"No", "요구사항 내용", "요구사항 ID", "담당", "요구사항명"},
                new Object[] {1, "관리자는 회원 목록을 조회할 수 있어야 한다.", "REQ-MBR-001", "가나다", "회원 목록 조회"},
                new Object[] {2, "소계", null, null, null},
                new Object[] {3, "비밀번호는 8자 이상이어야 한다.", "REQ-MBR-002", "가나다", "비밀번호 길이"});
        ObjectNode r = BaselineArtifacts.add(spec, "requirements", "우리회사_요구사항.xlsx", data, "20260101-000000");

        assertEquals(2, r.path("rows").asInt());
        assertEquals(4, r.path("headerRow").asInt());
        assertEquals(1, r.path("skipped").asInt());   // 번호 칸이 빈 '소계' 줄
        assertTrue(texts(r.path("mapped")).toString(), texts(r.path("mapped")).toString().contains("\"column\":\"요구사항ID\",\"from\":\"요구사항 ID\""));
        assertEquals(List.of("분류", "기준선 버전"), texts(r.path("empty")));
        assertEquals(List.of("No", "담당"), texts(r.path("unused")));
        assertFalse(r.has("replaced"));

        // 리플이 읽는 열 순서로 적혔다 — 없는 열은 빈 칸
        List<List<String>> saved = Xlsx.readFirstSheet(spec.root.resolve("artifacts/requirements-baseline.xlsx"));
        assertEquals(List.of("요구사항ID", "분류", "요구사항명", "요구사항 내용", "기준선 버전"), saved.get(0));
        assertEquals("REQ-MBR-002", Xlsx.cell(saved.get(2), 0));
        assertEquals("", Xlsx.cell(saved.get(2), 1));
        assertEquals("비밀번호는 8자 이상이어야 한다.", Xlsx.cell(saved.get(2), 3));
        // 받은 원본은 그대로 둔다
        assertTrue(Files.isRegularFile(spec.root.resolve(r.path("original").asText())));

        ArtifactIndex ix = new RippleEngine(new Spec(spec.root)).index();
        assertEquals("비밀번호 길이", ix.requirements.get("REQ-MBR-002").name());

        // 다시 올리면 전에 있던 파일은 지우지 않고 옮긴다
        ObjectNode again = BaselineArtifacts.add(spec, "requirements", "우리회사_요구사항.xlsx", data, "20260102-000000");
        assertTrue(Files.isRegularFile(spec.root.resolve(again.path("replaced").asText())));
    }

    @Test
    public void 꼭_있어야_하는_열이_없으면_받지_않고_그_파일의_머리글을_알려_준다() throws Exception {
        Spec spec = project();
        byte[] data = xlsx(
                new Object[] {"번호", "이름", "비고"},
                new Object[] {"PGM-001", "MemberService", ""});
        try {
            BaselineArtifacts.add(spec, "programs", "프로그램.xlsx", data, "20260101-000000");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("꼭 있어야 하는 열 [프로그램ID, 프로그램명, 경로]"));
            assertTrue(e.getMessage(), e.getMessage().contains("[번호, 이름, 비고]"));
        }
        assertFalse(Files.exists(spec.root.resolve("artifacts/program-list.xlsx")));
        assertFalse(Files.exists(spec.root.resolve("artifacts/원본")));
        try {
            BaselineArtifacts.add(spec, "programs", "프로그램.xls", data, "20260101-000000");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains(".xlsx 로 저장해"));
        }
        try {
            BaselineArtifacts.add(spec, "없는종류", "a.xlsx", data, "20260101-000000");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("없는 기준 산출물 종류"));
        }
    }

    @Test
    public void 소스와_맞지_않는_경로와_없는_번호를_짚어_준다() throws Exception {
        Spec spec = project();
        BaselineArtifacts.add(spec, "programs", "p.xlsx", xlsx(
                new Object[] {"프로그램ID", "프로그램명", "유형", "경로"},
                new Object[] {"PGM-001", "MemberService", "서비스", "src/main/java/shop/MemberService.java"},
                new Object[] {"PGM-002", "OrderService", "서비스", "shop/OrderService.java"}), "s");
        BaselineArtifacts.add(spec, "screens", "s.xlsx", xlsx(
                new Object[] {"화면ID", "화면명", "URL", "템플릿"},
                new Object[] {"SCR-001", "회원 목록", "/members", "member/list.html"}), "s");
        BaselineArtifacts.add(spec, "requirements", "r.xlsx", xlsx(
                new Object[] {"요구사항ID", "요구사항명", "요구사항 내용"},
                new Object[] {"REQ-001", "회원 목록", "회원 목록을 조회한다."}), "s");
        BaselineArtifacts.add(spec, "testcases", "t.xlsx", xlsx(
                new Object[] {"TC ID", "요구사항ID", "화면ID", "테스트명"},
                new Object[] {"TC-001", "REQ-001", "SCR-001", "목록 조회"},
                new Object[] {"TC-002", "REQ-999", "SCR-001", "없는 요구사항"}), "s");

        Spec now = new Spec(spec.root);
        ObjectNode st = BaselineArtifacts.status(now, new RippleEngine(now).index());
        assertEquals(4, st.path("have").asInt());
        assertEquals(6, st.path("total").asInt());
        String checks = st.path("checks").toString();
        assertTrue(checks, checks.contains("프로그램 목록의 경로 — 2건 가운데 소스에 있는 파일 1건"));
        assertTrue(checks, checks.contains("PGM-002 shop/OrderService.java"));
        assertTrue(checks, checks.contains("화면 설계서의 템플릿 — 1건 가운데 소스에 있는 파일 1건"));
        assertTrue(checks, checks.contains("TC-002 → REQ-999"));
        long bad = 0;
        for (JsonNode c : st.path("checks")) {
            bad += c.path("ok").asBoolean() ? 0 : 1;
        }
        assertEquals(2, bad);
    }

    @Test
    public void 빈_양식에는_리플이_읽는_열_이름만_있고_그대로_채워_올릴_수_있다() throws Exception {
        Path f = Files.createTempFile("form", ".xlsx");
        Files.write(f, BaselineArtifacts.form("rtm"));
        List<List<String>> rows = Xlsx.readFirstSheet(f);
        assertEquals(1, rows.size());
        assertEquals(List.of("요구사항ID", "화면ID", "프로그램ID", "TC ID"), rows.get(0));
    }
}
