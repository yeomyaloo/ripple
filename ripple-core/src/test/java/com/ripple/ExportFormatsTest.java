package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ripple.cli.Replayer;
import com.ripple.deliverable.Deliverables;
import com.ripple.deliverable.DesignStore;
import com.ripple.deliverable.Doc;
import com.ripple.deliverable.DocRenderer;
import com.ripple.deliverable.EvidenceStore;
import com.ripple.deliverable.HwpxWriter;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.ingest.DocParser;
import com.ripple.ingest.Extracted;
import com.ripple.web.PdfRenderer;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Assume;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** 한글(.hwpx)·PDF 내보내기 — 같은 내용이 들어가는지, 파일 구조가 맞는지. 한글 프로그램으로 여는 것은 여기서 확인하지 못한다. */
public class ExportFormatsTest {
    private static Doc sample() {
        Doc d = new Doc("design", "분석설계서");
        d.subject = "CR-900 비밀번호 규칙 <강화> & 안내";
        d.meta("변경요청", "CR-900").meta("작성자", "");
        Doc.Section s = d.section("summary", "1. 요약");
        s.text("첫 줄\n둘째 줄 — 특수문자 < > & \" 도 그대로");
        Doc.Table t = s.table("targets", "고칠 곳");
        t.columns("target", "대상", "change", "바꿀 내용", "note", "비고");
        t.row("src/main/java/com/example/Foo.java", "상수를 8 → 10 으로", "");
        t.row("SCR-001", "안내 문구\n두 줄", Doc.AFTER);
        s.table("none", "제외한 곳").columns("target", "대상").empty("제외한 곳 없음");
        return d;
    }

    private static Map<String, byte[]> unzip(byte[] zip) throws Exception {
        Map<String, byte[]> out = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                out.put(e.getName() + (e.getMethod() == ZipEntry.STORED ? "|stored" : ""), in.readAllBytes());
            }
        }
        return out;
    }

    private static Document xml(byte[] b) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(b));
    }

    private static List<String> texts(Extracted e) {
        return e.lines.stream().map(Extracted.Line::text).toList();
    }

    @Test
    public void 한글_파일은_꾸러미_구조와_표_모양이_맞고_내용이_그대로_들어간다() throws Exception {
        Doc d = sample();
        byte[] hwpx = HwpxWriter.write(d);
        Map<String, byte[]> files = unzip(hwpx);
        // mimetype 이 맨 앞에, 압축 없이
        assertEquals("mimetype|stored", files.keySet().iterator().next());
        assertEquals("application/hwp+zip", new String(files.get("mimetype|stored"), StandardCharsets.US_ASCII));
        for (String name : List.of("version.xml", "Contents/header.xml", "Contents/section0.xml", "Contents/content.hpf", "settings.xml",
                "META-INF/container.xml", "META-INF/manifest.xml")) {
            assertTrue(name, files.containsKey(name));
            xml(files.get(name));   // XML 로 읽힌다
        }
        Document sec = xml(files.get("Contents/section0.xml"));
        String hp = "http://www.hancom.co.kr/hwpml/2011/paragraph";
        NodeList tables = sec.getElementsByTagNameNS(hp, "tbl");
        assertEquals("표지 표 + 고칠 곳 표 (행 없는 표는 글로)", 2, tables.getLength());
        Element t = (Element) tables.item(1);
        assertEquals("3", t.getAttribute("rowCnt"));
        assertEquals("3", t.getAttribute("colCnt"));
        NodeList cells = t.getElementsByTagNameNS(hp, "tc");
        assertEquals(9, cells.getLength());
        // 칸 폭의 합이 표 폭과 같고, 칸 주소가 빠짐없이 매겨진다
        int tableWidth = Integer.parseInt(((Element) t.getElementsByTagNameNS(hp, "sz").item(0)).getAttribute("width"));
        int sum = 0;
        List<String> addr = new ArrayList<>();
        for (int i = 0; i < cells.getLength(); i++) {
            Element c = (Element) cells.item(i);
            Element a = (Element) c.getElementsByTagNameNS(hp, "cellAddr").item(0);
            addr.add(a.getAttribute("rowAddr") + ":" + a.getAttribute("colAddr"));
            if (i < 3) {
                sum += Integer.parseInt(((Element) c.getElementsByTagNameNS(hp, "cellSz").item(0)).getAttribute("width"));
            }
        }
        assertEquals(tableWidth, sum);
        assertEquals(List.of("0:0", "0:1", "0:2", "1:0", "1:1", "1:2", "2:0", "2:1", "2:2"), addr);
        // 본문이 쓰는 모양 번호가 모두 header.xml 에 정의되어 있다
        Document head = xml(files.get("Contents/header.xml"));
        String hh = "http://www.hancom.co.kr/hwpml/2011/head";
        for (String[] ref : new String[][] {{"run", "charPrIDRef", "charPr"}, {"p", "paraPrIDRef", "paraPr"}, {"tc", "borderFillIDRef", "borderFill"}}) {
            List<String> defined = new ArrayList<>();
            NodeList defs = head.getElementsByTagNameNS(hh, ref[2]);
            for (int i = 0; i < defs.getLength(); i++) {
                defined.add(((Element) defs.item(i)).getAttribute("id"));
            }
            NodeList uses = sec.getElementsByTagNameNS(hp, ref[0]);
            for (int i = 0; i < uses.getLength(); i++) {
                String id = ((Element) uses.item(i)).getAttribute(ref[1]);
                assertTrue(ref[1] + "=" + id + " 정의 없음 " + defined, defined.contains(id));
            }
        }
        // 리플의 한글 읽기로 다시 읽으면 같은 글이 나온다
        String all = String.join("\n", texts(DocParser.parse("out.hwpx", hwpx)));
        for (String want : List.of("분석설계서 — CR-900 비밀번호 규칙 <강화> & 안내", "1. 요약", "특수문자 < > & \" 도 그대로", "src/main/java/com/example/Foo.java",
                "상수를 8 → 10 으로", Doc.AFTER, Doc.TBD, "제외한 곳 없음")) {
            assertTrue(want + "\n" + all, all.contains(want));
        }
    }

    @Test
    public void 인쇄용_글은_특수문자를_그대로_보이게_하고_바깥_자원을_부르지_않는다() {
        String html = DocRenderer.html(sample());
        assertTrue(html.contains("CR-900 비밀번호 규칙 &lt;강화&gt; &amp; 안내"));
        assertTrue(html.contains("size:A4 landscape"));
        assertTrue(html.contains("<th>바꿀 내용</th>"));
        assertTrue(html.contains("<p>제외한 곳 없음</p>"));
        assertTrue("여러 줄 칸의 줄바꿈이 남는다", html.contains("<td>안내 문구\n두 줄</td>"));
        assertTrue(html.contains("<p>첫 줄\n둘째 줄"));
        assertFalse(html.contains("http://"));
        assertFalse(html.contains("https://"));
        assertFalse(html.contains("<script"));
    }

    @Test
    public void 브라우저가_있으면_PDF_에_한글_내용이_글자로_들어간다() throws Exception {
        Assume.assumeTrue("이 PC 에 Edge·Chrome 이 없어 건너뜀", PdfRenderer.findBrowser() != null);
        byte[] pdf = DocRenderer.render(sample(), "pdf");
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
        String all = String.join("\n", texts(DocParser.parse("out.pdf", pdf))).replaceAll("\\s+", "");
        for (String want : List.of("분석설계서", "CR-900", "고칠곳", "Foo.java", "제외한곳없음")) {
            assertTrue(want + "\n" + all, all.contains(want));
        }
    }

    @Test
    public void 실제_분석의_산출물_14종이_모두_한글_파일로_만들어진다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        Deliverables dv = new Deliverables(e.spec, e.index(), new EvidenceStore(e.workDir)).designs(new DesignStore(e.workDir));
        int n = 0;
        for (String type : dv.available(s)) {
            Doc d = dv.build(s, type);
            byte[] hwpx = DocRenderer.render(d, "hwpx");
            xml(unzip(hwpx).get("Contents/section0.xml"));
            String all = String.join("\n", texts(DocParser.parse(type + ".hwpx", hwpx)));
            assertTrue(type, all.contains(d.title));
            for (Doc.Section sec : d.sections) {
                assertTrue(type + " / " + sec.title, all.contains(sec.title.strip()));
            }
            n++;
        }
        assertTrue("산출물 " + n + "종", n >= 10);
    }
}
