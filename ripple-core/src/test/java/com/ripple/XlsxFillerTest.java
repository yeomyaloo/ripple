package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ripple.cli.Replayer;
import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.Doc;
import com.ripple.deliverable.TemplateRegistry;
import com.ripple.deliverable.XlsxFiller;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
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
import org.junit.Test;

/** 엑셀 템플릿에 직접 채우기 — 서식은 두고 값만, 줄이 모자라면 아래를 밀고, 적혀 있는 값은 덮어쓰지 않는다. */
public class XlsxFillerTest {
    private static final String NS = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";

    private static String s(String ref, int idx, int style) {
        return "<c r=\"" + ref + "\" s=\"" + style + "\" t=\"s\"><v>" + idx + "</v></c>";
    }

    /** 표지 칸 + 표시 + 머리글 줄 + 빈 줄 하나 + 합계 줄(수식·병합) 이 있는 템플릿. */
    private static byte[] template() throws Exception {
        String[] strings = {"프로젝트", "{{제목}} 시험", "번호", "구분", "대상", "변경 내용", "기대 결과", "확인자", "합계"};
        StringBuilder sst = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><sst " + NS + ">");
        for (String x : strings) {
            sst.append("<si><t>").append(x).append("</t></si>");
        }
        sst.append("</sst>");
        String sheet = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet " + NS + "><dimension ref=\"A1:F6\"/><sheetData>"
                + "<row r=\"1\">" + s("A1", 0, 1) + "<c r=\"B1\" s=\"2\"/></row>"
                + "<row r=\"2\">" + s("A2", 1, 1) + "</row>"
                + "<row r=\"4\">" + s("A4", 2, 3) + s("B4", 3, 3) + s("C4", 4, 3) + s("D4", 5, 3) + s("E4", 6, 3) + s("F4", 7, 3) + "</row>"
                + "<row r=\"5\" ht=\"30\" customHeight=\"1\"><c r=\"A5\" s=\"4\"/><c r=\"B5\" s=\"4\"/><c r=\"C5\" s=\"4\"/><c r=\"D5\" s=\"5\"/><c r=\"E5\" s=\"5\"/><c r=\"F5\" s=\"4\"/></row>"
                + "<row r=\"6\">" + s("A6", 8, 6) + "<c r=\"C6\" s=\"6\"><f>COUNTA(C5:C5)</f><v>0</v></c></row>"
                + "</sheetData><mergeCells count=\"1\"><mergeCell ref=\"A6:B6\"/></mergeCells></worksheet>";
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                + "<Override PartName=\"/xl/sharedStrings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml\"/>"
                + "<Override PartName=\"/xl/calcChain.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.calcChain+xml\"/></Types>");
        parts.put("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
        parts.put("xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><workbook " + NS
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"단위 테스트\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        parts.put("xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings\" Target=\"sharedStrings.xml\"/>"
                + "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/calcChain\" Target=\"calcChain.xml\"/></Relationships>");
        parts.put("xl/worksheets/sheet1.xml", sheet);
        parts.put("xl/sharedStrings.xml", sst.toString());
        parts.put("xl/calcChain.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><calcChain " + NS + "><c r=\"C6\" i=\"1\"/></calcChain>");
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bos)) {
            for (Map.Entry<String, String> e : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.finish();
            return bos.toByteArray();
        }
    }

    private static Map<String, String> unzip(byte[] b) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(b))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                out.put(e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    @Test
    public void 머리글_아래를_채우고_모자란_줄만큼_아래를_밀어_내린다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Doc d = new Deliverables(e.spec, e.index()).build(s, Deliverables.TEST);
        int n = s.trace.path("impacts").size();
        assertTrue("고칠 곳이 둘 이상이어야 줄을 민다", n >= 2);

        XlsxFiller.Result r = XlsxFiller.fill(template(), d);
        Map<String, String> out = unzip(r.xlsx());
        String sheet = out.get("xl/worksheets/sheet1.xml");

        // 표: 고칠 곳마다 한 줄, 첫 대상이 5행에
        assertEquals(1, r.report().tables.size());
        assertTrue(r.report().tables.get(0), r.report().tables.get(0).contains("← 리플 unit (" + n + "행)"));
        String first = s.trace.path("impacts").get(0).path("target").asText();
        assertTrue(sheet.contains("r=\"C5\"") && sheet.contains(first));
        // 본 줄의 서식과 높이를 새 줄도 쓴다
        assertTrue(sheet, sheet.matches("(?s).*<row[^>]*ht=\"30\"[^>]*r=\"" + (4 + n) + "\".*") || sheet.matches("(?s).*<row[^>]*r=\"" + (4 + n) + "\"[^>]*ht=\"30\".*"));
        assertTrue(sheet.contains("r=\"D" + (4 + n) + "\" s=\"5\""));
        // 합계 줄과 병합 칸이 n-1 줄 내려갔다
        assertTrue(sheet.contains("<row r=\"" + (5 + n) + "\">") && sheet.contains("r=\"C" + (5 + n) + "\""));
        assertTrue(sheet.contains("ref=\"A" + (5 + n) + ":B" + (5 + n) + "\""));
        // 합계 수식은 넣은 줄까지 넓힌다. 저장돼 있던 값(0)은 지우고, 열 때 다시 계산하게 한다
        assertTrue(sheet, sheet.contains("<f>COUNTA(C5:C" + (4 + n) + ")</f>"));
        assertFalse(sheet, sheet.contains("<f>COUNTA(C5:C" + (4 + n) + ")</f><v>"));
        assertTrue(out.get("xl/workbook.xml"), out.get("xl/workbook.xml").contains("fullCalcOnLoad=\"1\""));
        assertTrue(String.join("|", r.report().adjusted), String.join("|", r.report().adjusted).contains("줄 " + (n - 1) + "개를 끼워 넣으면서"));
        assertTrue(String.join("|", r.report().adjusted).contains("수식 1개"));
        assertFalse(String.join("|", r.report().unmappedColumns).contains("수식"));
        // 양식에만 있는 열은 비워 두고 알린다
        assertTrue(String.join("|", r.report().unmappedColumns).contains("'확인자'"));
        // 항목 칸과 표시
        assertTrue(r.report().labels.contains("프로젝트"));
        assertEquals(1, r.report().marks.size());
        assertTrue(sheet.contains(s.cr.path("title").asText() + " 시험"));
        // 계산 순서 표는 지운다 (엑셀이 다시 만든다)
        assertFalse(out.containsKey("xl/calcChain.xml"));
        assertFalse(out.get("[Content_Types].xml").contains("calcChain"));
        assertFalse(out.get("xl/_rels/workbook.xml.rels").contains("calcChain"));
        // 읽을 수 있는 엑셀이다
        com.ripple.ingest.Extracted x = com.ripple.ingest.DocParser.parse("out.xlsx", r.xlsx());
        assertTrue(x.status.usable());
    }

    private static byte[] zip(Map<String, String> parts) throws Exception {
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bos)) {
            for (Map.Entry<String, String> e : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.finish();
            return bos.toByteArray();
        }
    }

    /**
     * 두 줄 머리글(세로 병합 + 묶음 제목) + 본 줄(가로 병합·조건부 서식) + 합계 수식 + 인쇄 영역 + 다른 시트의 참조 + 차트 + 엑셀 표가 있는 템플릿.
     * 4행: 번호 | 구분 | 시험 내용(C4:E4)        | 확인자     5행: . | . | 대상 | 변경 내용 | 기대 결과 | .
     */
    private static byte[] rich() throws Exception {
        Map<String, String> parts = new LinkedHashMap<>(unzip(template()));
        parts.remove("xl/calcChain.xml");
        String[] strings = {"번호", "구분", "시험 내용", "확인자", "대상", "변경 내용", "기대 결과", "합계"};
        StringBuilder sst = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><sst " + NS + ">");
        for (String x : strings) {
            sst.append("<si><t>").append(x).append("</t></si>");
        }
        parts.put("xl/sharedStrings.xml", sst.append("</sst>").toString());
        parts.put("xl/worksheets/sheet1.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet " + NS + "><sheetData>"
                + "<row r=\"4\">" + s("A4", 0, 3) + s("B4", 1, 3) + s("C4", 2, 3) + "<c r=\"D4\" s=\"3\"/><c r=\"E4\" s=\"3\"/>" + s("F4", 3, 3) + "<c r=\"G4\" s=\"3\"/></row>"
                + "<row r=\"5\"><c r=\"A5\" s=\"3\"/><c r=\"B5\" s=\"3\"/>" + s("C5", 4, 3) + s("D5", 5, 3) + s("E5", 6, 3) + "<c r=\"F5\" s=\"3\"/><c r=\"G5\" s=\"3\"/></row>"
                + "<row r=\"6\"><c r=\"A6\" s=\"4\"/><c r=\"B6\" s=\"4\"/><c r=\"C6\" s=\"4\"/><c r=\"D6\" s=\"5\"/><c r=\"E6\" s=\"5\"/><c r=\"F6\" s=\"4\"/><c r=\"G6\" s=\"4\"/><c r=\"H6\" s=\"4\"><f>LEN(C6)+$H$1</f><v>0</v></c></row>"
                + "<row r=\"7\">" + s("A7", 7, 6) + "<c r=\"C7\" s=\"6\"><f>COUNTA(C6:C6)&amp;\"건 (C6 기준)\"</f><v>0건 (C6 기준)</v></c></row>"
                + "</sheetData><mergeCells count=\"5\"><mergeCell ref=\"A4:A5\"/><mergeCell ref=\"B4:B5\"/><mergeCell ref=\"C4:E4\"/><mergeCell ref=\"F4:G5\"/><mergeCell ref=\"F6:G6\"/></mergeCells>"
                + "<conditionalFormatting sqref=\"A6:G6\"><cfRule type=\"expression\" dxfId=\"0\" priority=\"1\"><formula>$B6=\"필수\"</formula></cfRule></conditionalFormatting>"
                + "<dataValidations count=\"1\"><dataValidation type=\"list\" sqref=\"B6\"><formula1>\"필수,선택\"</formula1></dataValidation></dataValidations>"
                + "<tableParts count=\"1\"><tablePart r:id=\"rId1\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"/></tableParts></worksheet>");
        parts.put("xl/worksheets/_rels/sheet1.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/table\" Target=\"../tables/table1.xml\"/></Relationships>");
        parts.put("xl/tables/table1.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><table " + NS + " id=\"1\" name=\"T1\" displayName=\"T1\" ref=\"A5:G6\">"
                + "<autoFilter ref=\"A5:G6\"/><tableColumns count=\"7\"/></table>");
        parts.put("xl/worksheets/sheet2.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet " + NS + "><sheetData>"
                + "<row r=\"1\"><c r=\"A1\"><f>'단위 테스트'!C7</f><v>0</v></c><c r=\"B1\"><f>COUNTA('단위 테스트'!C6:C6)+A6</f><v>0</v></c></row></sheetData></worksheet>");
        parts.put("xl/charts/chart1.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\">"
                + "<c:f>'단위 테스트'!$C$6:$C$6</c:f><c:f>'단위 테스트'!$A$6</c:f></c:chartSpace>");
        parts.put("xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><workbook " + NS
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"단위 테스트\" sheetId=\"1\" r:id=\"rId1\"/>"
                + "<sheet name=\"요약\" sheetId=\"2\" r:id=\"rId4\"/></sheets><definedNames>"
                + "<definedName name=\"_xlnm.Print_Area\" localSheetId=\"0\">'단위 테스트'!$A$1:$G$7</definedName>"
                + "<definedName name=\"_xlnm.Print_Titles\" localSheetId=\"0\">'단위 테스트'!$4:$5</definedName></definedNames></workbook>");
        parts.put("xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings\" Target=\"sharedStrings.xml\"/>"
                + "<Relationship Id=\"rId4\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet2.xml\"/></Relationships>");
        return zip(parts);
    }

    @Test
    public void 두_줄_머리글_표를_채우고_밀린_줄의_수식과_범위를_함께_맞춘다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Doc d = new Deliverables(e.spec, e.index()).build(s, Deliverables.TEST);
        int n = s.trace.path("impacts").size();
        int last = 5 + n;      // 채운 마지막 줄
        int sum = 6 + n;       // 내려간 합계 줄

        XlsxFiller.Result r = XlsxFiller.fill(rich(), d);
        Map<String, String> out = unzip(r.xlsx());
        String sheet = out.get("xl/worksheets/sheet1.xml");

        // 두 줄 머리글 — 열마다 맨 아래 제목으로 맞추고, 6행부터 채운다
        assertEquals(1, r.report().tables.size());
        assertTrue(r.report().tables.get(0), r.report().tables.get(0).contains("4~5행의 표 [번호, 구분, 대상, 변경 내용, 기대 결과, 확인자]"));
        assertTrue(r.report().tables.get(0).contains("(" + n + "행)"));
        String first = s.trace.path("impacts").get(0).path("target").asText();
        assertTrue(sheet, sheet.matches("(?s).*<c r=\"C6\"[^>]*>(?:(?!</c>).)*" + java.util.regex.Pattern.quote(first) + ".*"));
        // 본 줄의 가로 병합을 새 줄에도, 합계 줄은 내려가고
        assertTrue(sheet.contains("ref=\"F6:G6\"") && sheet.contains("ref=\"F" + last + ":G" + last + "\""));
        assertTrue(sheet.contains("<row r=\"" + sum + "\">"));
        // 수식: 범위는 넓히고, 글자 안의 'C6' 은 건드리지 않는다
        assertTrue(sheet, sheet.contains("COUNTA(C6:C" + last + ")&amp;\"건 (C6 기준)\""));
        // 조건부 서식: 범위는 넓히고 규칙의 기준 칸($B6)은 그대로
        assertTrue(sheet, sheet.contains("sqref=\"A6:G" + last + "\""));
        assertTrue(sheet.contains("$B6="));
        // 엑셀 표 범위, 인쇄 영역(인쇄 제목 줄은 그대로), 다른 시트의 참조, 차트 범위
        assertTrue(out.get("xl/tables/table1.xml"), out.get("xl/tables/table1.xml").contains("ref=\"A5:G" + last + "\"><autoFilter ref=\"A5:G" + last + "\""));
        String wb = out.get("xl/workbook.xml");
        assertTrue(wb, wb.contains("'단위 테스트'!$A$1:$G$" + sum + "<"));
        assertTrue(wb, wb.contains("'단위 테스트'!$4:$5<"));
        assertTrue(wb.contains("fullCalcOnLoad=\"1\""));
        String other = out.get("xl/worksheets/sheet2.xml");
        assertTrue(other, other.contains("'단위 테스트'!C" + sum + "</f>"));
        assertTrue(other, other.contains("COUNTA('단위 테스트'!C6:C" + last + ")+A6</f>"));   // 자기 시트의 A6 은 그대로
        assertFalse(other.contains("<v>"));
        assertTrue(out.get("xl/charts/chart1.xml").contains("<c:f>'단위 테스트'!$C$6:$C$" + last + "</c:f><c:f>'단위 테스트'!$A$6:$A$" + last + "</c:f>"));
        // 한 칸에 걸린 입력 제한도 채운 줄까지
        assertTrue(sheet, sheet.contains("sqref=\"B6:B" + last + "\""));
        // 본 줄의 계산 열은 새 줄에도 이어 채운다 (고정한 칸 $H$1 은 그대로)
        assertTrue(sheet, sheet.contains("<f>LEN(C6)+$H$1</f>") && sheet.contains("<f>LEN(C" + last + ")+$H$1</f>"));
        assertTrue(String.join("|", r.report().adjusted).contains("수식 열 1개를 아래 줄에도 이어 채웠습니다"));
        String adj = String.join("|", r.report().adjusted);
        for (String want : new String[] {"수식 3개", "조건부 서식·입력 제한 등 범위 2개", "이름 정의(인쇄 영역 등) 1개", "차트 자료 범위 2개", "엑셀 표 범위 1개", "다시 계산"}) {
            assertTrue(adj, adj.contains(want));
        }
        assertTrue(com.ripple.ingest.DocParser.parse("out.xlsx", r.xlsx()).status.usable());
    }

    @Test
    public void 수식의_칸_번호만_줄_넣기에_맞춘다() {
        java.util.List<XlsxFiller.Op> ops = java.util.List.of(new XlsxFiller.Op("시트", 5, 4, 4));
        // 넣은 줄 아래는 내리고, 채운 표를 끝까지 가리키던 범위는 넓힌다
        assertEquals("COUNTA(C5:C9)", XlsxFiller.adjustFormula("COUNTA(C5:C5)", "시트", ops));
        assertEquals("C10+$D$11-A5", XlsxFiller.adjustFormula("C6+$D$7-A5", "시트", ops));
        assertEquals("SUM(C1:C5)", XlsxFiller.adjustFormula("SUM(C1:C5)", "시트", ops));          // 표 위에서 시작한 범위는 넓히지 않는다
        assertEquals("SUM(C4:C9)", XlsxFiller.adjustFormula("SUM(C4:C5)", "시트", ops));          // 머리글부터 잡은 범위는 넓힌다
        assertEquals("SUM(C2:C12)", XlsxFiller.adjustFormula("SUM(C2:C8)", "시트", ops));         // 넣은 곳을 걸친 범위
        // 글자·함수 이름·다른 시트·다른 파일은 건드리지 않는다
        assertEquals("\"A6\"&B10", XlsxFiller.adjustFormula("\"A6\"&B6", "시트", ops));
        assertEquals("LOG10(A10)+DAYS360(A10,B10)", XlsxFiller.adjustFormula("LOG10(A6)+DAYS360(A6,B6)", "시트", ops));
        assertEquals("다른!A6+A10", XlsxFiller.adjustFormula("다른!A6+A6", "시트", ops));
        assertEquals("시트!A10+'시트'!B10+A6", XlsxFiller.adjustFormula("시트!A6+'시트'!B6+A6", "다른", ops));
        assertEquals("[1]시트!A6", XlsxFiller.adjustFormula("[1]시트!A6", "시트", ops));
        // 줄을 두 번 넣으면 차례로
        assertEquals("A20", XlsxFiller.adjustFormula("A6", "시트", java.util.List.of(new XlsxFiller.Op("시트", 5, 4, 4), new XlsxFiller.Op("시트", 9, 10, 4))));
        assertEquals("A5:G9 B12", XlsxFiller.adjustRefs("A5:G5 B8", "시트", ops));
        // 엑셀은 한 칸 범위를 한 칸으로 적는다 — 입력 제한·차트 자료처럼 '이 칸들'을 가리키는 곳은 범위로 넓힌다. 수식의 한 칸은 그대로
        assertEquals("B5:B9", XlsxFiller.adjustRefs("B5", "시트", ops));
        assertEquals("B5*2", XlsxFiller.adjustFormula("B5*2", "시트", ops));
        // 이어 채우기 — 줄 번호에 $ 가 없는 칸만 내린다
        assertEquals("IF(G8=\"\",\"\",G8-$B$2)+SUM(C$6:C8)", XlsxFiller.fillDown("IF(G6=\"\",\"\",G6-$B$2)+SUM(C$6:C6)", 2));
        assertEquals("'시트'!$1:$3,'시트'!$A$1:$G$11", XlsxFiller.adjustFormula("'시트'!$1:$3,'시트'!$A$1:$G$7", null, ops));
    }

    @Test
    public void 이미_값이_적힌_표는_덮어쓰지_않는다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Doc d = new Deliverables(e.spec, e.index()).build(s, Deliverables.TEST);
        byte[] once = XlsxFiller.fill(template(), d).xlsx();
        XlsxFiller.Result again = XlsxFiller.fill(once, d);
        assertTrue(again.report().tables.isEmpty());
        assertEquals(unzip(once).get("xl/worksheets/sheet1.xml").replaceAll("\\s+", ""), unzip(again.xlsx()).get("xl/worksheets/sheet1.xml").replaceAll("\\s+", ""));
    }

    @Test
    public void 등록한_엑셀_양식이_있으면_엑셀로_뽑을_때_그_양식에_채운다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Path root = Files.createTempDirectory("xl-root");
        Path src = root.resolve("시험양식.xlsx");
        Files.write(src, template());
        TemplateRegistry reg = TemplateRegistry.register(root, Deliverables.TEST, src, "시험양식.xlsx", false, "layout: {}\n");
        assertTrue(reg.xlsxFor(Deliverables.TEST) != null && reg.fileFor(Deliverables.TEST) == null);
        Doc d = new Deliverables(e.spec, e.index()).build(s, Deliverables.TEST);
        String sheet = unzip(reg.render(d, Deliverables.TEST, "xlsx")).get("xl/worksheets/sheet1.xml");
        assertTrue(sheet.contains(s.trace.path("impacts").get(0).path("target").asText()));
        // 워드로 뽑으면 엑셀 양식을 쓰지 않는다 (리플 기본 양식)
        assertTrue(unzip(reg.render(d, Deliverables.TEST, "docx")).containsKey("word/document.xml"));
    }
}
