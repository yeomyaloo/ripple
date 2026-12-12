package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.deliverable.TestRunFiller;
import com.ripple.deliverable.TestScript;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;

/** 테스트케이스 블록 양식 — 시험 기록을 검사하고, 블록·STEP 을 복사해 채우고, 캡처 자리에 그림을 넣는다. */
public class TestRunFillerTest {
    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private static String p(String text) {
        return "<w:p><w:r><w:t xml:space=\"preserve\">" + text + "</w:t></w:r></w:p>";
    }

    private static String h(String text) {
        return "<w:p><w:pPr><w:pStyle w:val=\"2\"/></w:pPr><w:r><w:t xml:space=\"preserve\">" + text + "</w:t></w:r></w:p>";
    }

    private static String tbl(String[]... rows) {
        StringBuilder b = new StringBuilder("<w:tbl>");
        for (String[] r : rows) {
            b.append("<w:tr>");
            for (String c : r) {
                b.append("<w:tc>").append(p(c)).append("</w:tc>");
            }
            b.append("</w:tr>");
        }
        return b.append("</w:tbl>").toString();
    }

    private static String block(String id, String kind) {
        String step = p("STEP 1") + tbl(new String[] {"수행 내용", "(예: 버튼 클릭)"}, new String[] {"입력 데이터", "(예: 값)"},
                new String[] {"기대 결과", "(예: 목록 표시)"}, new String[] {"실제 결과", "(수행 후 입력)"}, new String[] {"판정", "□ 성공    □ 실패    □ 보류"})
                + p("▣ 실행 화면 캡처") + tbl(new String[] {"[ 캡처 이미지 붙여넣기 ]"}) + p("[그림 " + id + "-1-a] 실행 화면 캡처 — (설명 입력)")
                + p("▣ 요청 Payload 캡처") + tbl(new String[] {"[ 캡처 이미지 붙여넣기 ]"}) + p("[그림 " + id + "-1-b] 요청 Payload 캡처 — (설명 입력)")
                + p("▣ 응답 데이터 캡처") + tbl(new String[] {"[ 캡처 이미지 붙여넣기 ]"}) + p("[그림 " + id + "-1-c] 응답 데이터 캡처 — (설명 입력)");
        return h(id + "  (테스트명 입력)")
                + tbl(new String[] {"TC ID", id, "테스트 구분", kind}, new String[] {"요구사항 ID", "(예: CR-001-01)", "화면 ID / 명", "(예: SCR-0101)"},
                        new String[] {"수행자", "", "수행 일시", "2026-  -     :"})
                + step + step.replace("STEP 1", "STEP 2").replace("-1-", "-2-")
                + p("▣ 최종 판정") + tbl(new String[] {"최종 판정", "□ 성공  □ 실패  □ 보류", "결함 ID", "(실패 시 입력)"}, new String[] {"비고", ""});
    }

    /** 가상 양식 — 표지, 요약, 목록, 단위·통합 예시 블록, 결함 목록, 승인 */
    private static byte[] template() throws Exception {
        String body = p("(프로젝트명)") + p("CR 번호 : (CR-YYYY-NNN)")
                + tbl(new String[] {"작성일", "2026-  -  "}, new String[] {"작성자", ""}, new String[] {"검토자", ""})
                + h("2. 테스트 결과 요약")
                + tbl(new String[] {"구분", "전체", "성공", "실패", "보류", "통과율", "결함 수"}, new String[] {"단위 테스트", "", "", "", "", "   %", ""},
                        new String[] {"통합 테스트", "", "", "", "", "   %", ""}, new String[] {"합계", "", "", "", "", "   %", ""})
                + h("2.1 종합 의견") + p("(예: 전체 N건 중 N건 성공.)")
                + h("3. 테스트케이스 목록")
                + tbl(new String[] {"TC ID", "구분", "요구사항 ID", "화면 / 기능", "테스트명", "결과", "비고"}, new String[] {"TC-UT-001", "단위", "", "", "", "", ""},
                        new String[] {"", "", "", "", "", "", ""})
                + h("4. 테스트케이스 상세") + block("TC-UT-001", "단위") + block("TC-IT-001", "통합")
                + h("5. 결함 목록") + tbl(new String[] {"결함 ID", "TC ID", "결함 내용"}, new String[] {"DEF-001", "", ""})
                + h("6. 확인 및 승인") + tbl(new String[] {"구분", "성명", "일자"}, new String[] {"작성", "", ""});
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:document xmlns:w=\"" + W + "\"><w:body>" + body
                + "<w:sectPr/></w:body></w:document>";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bos)) {
            Map<String, String> parts = new LinkedHashMap<>();
            parts.put("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>");
            parts.put("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>");
            parts.put("word/document.xml", xml);
            for (Map.Entry<String, String> e : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    private static ObjectNode step(int no, String verdict, String screen) {
        ObjectNode s = Json.obj();
        s.put("no", no);
        s.put("action", "조작 " + no);
        s.put("input", "값 " + no);
        s.put("expected", "기대 " + no);
        s.put("actual", "실제 " + no);
        s.put("verdict", verdict);
        ObjectNode c = s.putObject("captures");
        c.put("screen", screen);
        c.put("request", "");
        c.put("response", "");
        return s;
    }

    private static ObjectNode testCase(String id, String kind, String covers, String verdict, ObjectNode... steps) {
        ObjectNode c = Json.obj();
        c.put("id", id);
        c.put("kind", kind);
        c.put("name", id + " 시험");
        c.putArray("covers").add(covers);
        c.put("requirementId", "REQ-MBR-004");
        c.put("screen", "SCR-MBR-001");
        c.put("by", "가상시험자");
        c.put("at", "2026-11-02 10:30");
        ArrayNode a = c.putArray("steps");
        for (ObjectNode s : steps) {
            a.add(s);
        }
        c.put("verdict", verdict);
        c.put("defectId", "");
        c.put("note", "");
        return c;
    }

    private static Path run(ObjectNode... cases) throws Exception {
        Path dir = Files.createTempDirectory("run");
        Files.createDirectories(dir.resolve("cases"));
        Files.createDirectories(dir.resolve("evidence"));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB), "png", bos);
        Files.write(dir.resolve("evidence/a.png"), bos.toByteArray());
        Files.writeString(dir.resolve("evidence/fake.png"), "그림 아님");
        for (ObjectNode c : cases) {
            Files.writeString(dir.resolve("cases/" + c.path("id").asText() + ".json"), Json.pretty(c), StandardCharsets.UTF_8);
        }
        return dir;
    }

    @Test
    public void 분석과_이어지지_않거나_증적이_없는_성공은_채우지_않는다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Path dir = run(
                testCase("TC-UT-001", "단위", "UT-99", "PASS", step(1, "PASS", "evidence/a.png")),          // 분석에 없는 시험 항목
                testCase("TC-UT-002", "단위", "UT-01", "PASS", step(1, "PASS", "")),                         // 성공인데 캡처 없음
                testCase("TC-UT-003", "단위", "UT-01", "PASS", step(1, "PASS", "evidence/fake.png")),        // 그림이 아님
                testCase("TC-UT-004", "단위", "UT-01", "PASS", step(1, "PASS", "evidence/a.png"), step(2, "FAIL", "")),   // 실패가 있는데 최종 성공
                testCase("TC-UT-005", "화면", "UT-01", "FAIL", step(1, "OK", "../x.png")));                  // 구분·판정 값, 폴더 밖
        TestRunFiller.Result r = TestRunFiller.fill(template(), s, "가상 프로젝트", dir, TestScript.ids(s));
        assertFalse(r.ok());
        String all = String.join("\n", r.errors());
        assertTrue(all, all.contains("TC-UT-001 — 이 분석의 시험 항목이 아닙니다: UT-99"));
        assertTrue(all, all.contains("TC-UT-002 STEP 1 — 성공인데 실행 화면 캡처가 없습니다"));
        assertTrue(all, all.contains("TC-UT-003 STEP 1 — 그림 파일(PNG·JPEG)이 아니거나"));
        assertTrue(all, all.contains("TC-UT-004 — 실패·보류 STEP 이 있는데 최종 판정이 성공입니다"));
        assertTrue(all, all.contains("TC-UT-005 — 구분(kind)은 단위 또는 통합"));
        assertTrue(all, all.contains("TC-UT-005 STEP 1 — 판정은 PASS · FAIL · HOLD"));
        assertTrue(all, all.contains("캡처 파일이 없거나 시험 기록 폴더 밖입니다"));
        assertEquals(null, r.docx());
        // 시험 기록이 없을 때도 이유를 말한다
        assertFalse(TestRunFiller.fill(template(), s, "가상 프로젝트", Files.createTempDirectory("empty"), TestScript.ids(s)).ok());
    }

    @Test
    public void 블록과_STEP을_시험_수만큼_복사해_채우고_캡처_자리에_그림을_넣는다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Path dir = run(
                testCase("TC-IT-001", "통합", "UT-02", "PASS", step(1, "PASS", "evidence/a.png")),
                testCase("TC-UT-001", "단위", "UT-01", "PASS", step(1, "PASS", "evidence/a.png"), step(2, "PASS", "evidence/a.png"), step(3, "PASS", "evidence/a.png")),
                testCase("TC-UT-002", "단위", "UT-01", "FAIL", step(1, "FAIL", "evidence/a.png")));
        TestRunFiller.Result r = TestRunFiller.fill(template(), s, "가상 프로젝트", dir, TestScript.ids(s));
        assertTrue(String.valueOf(r.errors()), r.ok());
        Map<String, byte[]> parts = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(r.docx()))) {
            for (ZipEntry en = zip.getNextEntry(); en != null; en = zip.getNextEntry()) {
                parts.put(en.getName(), zip.readAllBytes());
            }
        }
        for (String name : new String[] {"word/document.xml", "word/_rels/document.xml.rels", "[Content_Types].xml"}) {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(parts.get(name)));
        }
        String xml = new String(parts.get("word/document.xml"), StandardCharsets.UTF_8);
        String text = xml.replaceAll("<[^>]+>", "\n").replaceAll("\n+", "\n");
        // 표지
        assertTrue(text, text.contains("가상 프로젝트") && text.contains("CR 번호 : CR-001"));
        assertTrue(text, text.contains("2026-11-02") && text.contains("가상시험자"));
        // 블록: 단위 2건 다음에 통합 1건. 양식의 예시 제목은 남지 않는다
        int u1 = text.indexOf("TC-UT-001  TC-UT-001 시험");
        int u2 = text.indexOf("TC-UT-002  TC-UT-002 시험");
        int i1 = text.indexOf("TC-IT-001  TC-IT-001 시험");
        assertTrue(text, u1 > 0 && u1 < u2 && u2 < i1);
        assertFalse(text.contains("(테스트명 입력)"));
        // STEP 은 기록된 수만큼 (3 + 1 + 1), 캡처는 STEP 마다 한 장씩 5장
        assertEquals(5, text.split("\nSTEP \\d\n", -1).length - 1);
        assertEquals(5, parts.keySet().stream().filter(k -> k.startsWith("word/media/ripple-capture-")).count());
        assertEquals(5, xml.split("r:embed=\"rIdRippleCap", -1).length - 1);
        // 캡처가 없는 자리(요청·응답)는 없다고 적는다 — 5 STEP × 2
        assertEquals(10, text.split("\\(캡처 없음\\)", -1).length - 1);
        assertTrue(text, text.contains("[그림 TC-UT-001-3-a] 실행 화면 캡처 — 조작 3"));
        // 판정 표시
        assertTrue(text, text.contains("■ 성공    □ 실패    □ 보류"));
        assertTrue(text, text.contains("□ 성공    ■ 실패    □ 보류"));
        assertTrue(text, text.contains("□ 성공  ■ 실패  □ 보류"));
        // 요약: 단위 2건 중 1건 성공 50 %, 통합 1건 100 %, 합계 3건 67 %
        assertTrue(text, text.contains("50 %") && text.contains("100 %") && text.contains("67 %"));
        assertTrue(text, text.contains("전체 3건 중 2건 성공"));
        // 결함 목록·승인은 손대지 않는다
        assertTrue(text, text.contains("DEF-001") && text.contains("6. 확인 및 승인"));
        assertTrue(r.report().get(0).contains("테스트케이스 3건") && r.report().get(0).contains("캡처 5장"));
    }
}
