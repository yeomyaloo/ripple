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
        // 합계 줄과 병합 칸이 n-1 줄 내려갔다. 수식은 고치지 않고 그렇다고 알린다
        assertTrue(sheet.contains("<row r=\"" + (5 + n) + "\">") && sheet.contains("r=\"C" + (5 + n) + "\""));
        assertTrue(sheet.contains("ref=\"A" + (5 + n) + ":B" + (5 + n) + "\""));
        assertTrue(String.join("|", r.report().unmappedColumns).contains("수식"));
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
