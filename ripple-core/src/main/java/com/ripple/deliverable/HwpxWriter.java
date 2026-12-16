package com.ripple.deliverable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 한글(.hwpx) 내보내기 — 한글 표준 개방형 문서(OWPML, zip 안의 XML). 외부 라이브러리 없음.
 *
 * <p>세로 A4 에 제목·표지 표·구역 제목·문단·표만 있는 단순한 모양이다. 그림(화면 캡처)은 넣지 않고 설명과 파일 이름만 적는다.
 * 옛 한글 형식(.hwp, 2진 파일)은 만들지 않는다.
 */
public final class HwpxWriter {
    /** 본문 폭 — 세로 A4(59528) 에서 좌우 여백 20mm(5669)씩 뺀 것. 단위는 1/7200 인치 */
    private static final int TEXT_WIDTH = 59528 - 5669 * 2;
    private static final String NS = " xmlns:ha=\"http://www.hancom.co.kr/hwpml/2011/app\" xmlns:hp=\"http://www.hancom.co.kr/hwpml/2011/paragraph\""
            + " xmlns:hp10=\"http://www.hancom.co.kr/hwpml/2016/paragraph\" xmlns:hs=\"http://www.hancom.co.kr/hwpml/2011/section\""
            + " xmlns:hc=\"http://www.hancom.co.kr/hwpml/2011/core\" xmlns:hh=\"http://www.hancom.co.kr/hwpml/2011/head\""
            + " xmlns:hhs=\"http://www.hancom.co.kr/hwpml/2011/history\" xmlns:hm=\"http://www.hancom.co.kr/hwpml/2011/master-page\""
            + " xmlns:hpf=\"http://www.hancom.co.kr/schema/2011/hpf\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\""
            + " xmlns:opf=\"http://www.idpf.org/2007/opf/\" xmlns:ooxmlchart=\"http://www.hancom.co.kr/hwpml/2016/ooxmlchart\""
            + " xmlns:hwpunitchar=\"http://www.hancom.co.kr/hwpml/2016/HwpUnitChar\" xmlns:epub=\"http://www.idpf.org/2007/ops\""
            + " xmlns:config=\"urn:oasis:names:tc:opendocument:xmlns:config:1.0\"";
    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\" ?>";
    // 글자 모양: 0 본문 10pt · 1 제목 16pt 굵게 · 2 구역 제목 12pt 굵게 · 3 굵게 10pt(표 설명) · 4 표 안 9pt · 5 표 머리 9pt 굵게
    private static final int BODY = 0;
    private static final int TITLE = 1;
    private static final int HEAD = 2;
    private static final int BOLD = 3;
    private static final int CELL = 4;
    private static final int CELL_BOLD = 5;
    // 테두리·채움: 1 없음 · 2 글자 기본 · 3 표 칸(실선) · 4 표 머리(실선 + 회색)

    private int nextId = 1;

    private HwpxWriter() {
    }

    public static byte[] write(Doc d) {
        HwpxWriter w = new HwpxWriter();
        String section = w.section(d);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bos, StandardCharsets.UTF_8)) {
            // mimetype 은 맨 앞에, 압축하지 않고
            byte[] mime = "application/hwp+zip".getBytes(StandardCharsets.US_ASCII);
            ZipEntry me = new ZipEntry("mimetype");
            me.setMethod(ZipEntry.STORED);
            me.setSize(mime.length);
            me.setCompressedSize(mime.length);
            CRC32 crc = new CRC32();
            crc.update(mime);
            me.setCrc(crc.getValue());
            zip.putNextEntry(me);
            zip.write(mime);
            zip.closeEntry();
            put(zip, "version.xml", XML + "<hv:HCFVersion xmlns:hv=\"http://www.hancom.co.kr/hwpml/2011/version\" tagetApplication=\"WORDPROCESSOR\""
                    + " major=\"5\" minor=\"1\" micro=\"0\" buildNumber=\"1\" os=\"1\" xmlVersion=\"1.4\" application=\"Ripple\" appVersion=\"1.0\"/>");
            put(zip, "Contents/header.xml", header());
            put(zip, "Contents/section0.xml", section);
            put(zip, "Contents/content.hpf", XML + "<opf:package" + NS + " version=\"\" unique-identifier=\"\" id=\"\">"
                    + "<opf:metadata><opf:title>" + esc(d.heading()) + "</opf:title><opf:language>ko</opf:language>"
                    + "<opf:meta name=\"creator\" content=\"text\">Ripple</opf:meta></opf:metadata>"
                    + "<opf:manifest><opf:item id=\"header\" href=\"Contents/header.xml\" media-type=\"application/xml\"/>"
                    + "<opf:item id=\"section0\" href=\"Contents/section0.xml\" media-type=\"application/xml\"/>"
                    + "<opf:item id=\"settings\" href=\"settings.xml\" media-type=\"application/xml\"/></opf:manifest>"
                    + "<opf:spine><opf:itemref idref=\"header\" linear=\"yes\"/><opf:itemref idref=\"section0\" linear=\"yes\"/></opf:spine>"
                    + "</opf:package>");
            put(zip, "settings.xml", XML + "<ha:HWPApplicationSetting xmlns:ha=\"http://www.hancom.co.kr/hwpml/2011/app\""
                    + " xmlns:config=\"urn:oasis:names:tc:opendocument:xmlns:config:1.0\"><ha:CaretPosition listIDRef=\"0\" paraIDRef=\"0\" pos=\"0\"/>"
                    + "</ha:HWPApplicationSetting>");
            put(zip, "META-INF/container.xml", XML + "<ocf:container xmlns:ocf=\"urn:oasis:names:tc:opendocument:xmlns:container\""
                    + " xmlns:hpf=\"http://www.hancom.co.kr/schema/2011/hpf\"><ocf:rootfiles>"
                    + "<ocf:rootfile full-path=\"Contents/content.hpf\" media-type=\"application/hwpml-package+xml\"/>"
                    + "</ocf:rootfiles></ocf:container>");
            put(zip, "META-INF/manifest.xml", XML + "<odf:manifest xmlns:odf=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\"/>");
            put(zip, "Preview/PrvText.txt", d.heading() + "\r\n");
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return bos.toByteArray();
    }

    // ---------------------------------------------------------------- 본문

    private String section(Doc d) {
        StringBuilder b = new StringBuilder(XML).append("<hs:sec").append(NS).append(">");
        // 첫 문단이 쪽 설정을 갖는다
        b.append("<hp:p id=\"0\" paraPrIDRef=\"1\" styleIDRef=\"0\" pageBreak=\"0\" columnBreak=\"0\" merged=\"0\">")
                .append("<hp:run charPrIDRef=\"").append(TITLE).append("\">").append(SEC_PR).append("</hp:run>")
                .append(run(d.heading(), TITLE)).append("</hp:p>");
        if (!d.meta.isEmpty()) {
            List<List<String>> rows = new ArrayList<>();
            for (String[] m : d.meta) {
                rows.add(List.of(m[0], m[1]));
            }
            b.append(table(List.of("항목", "내용"), rows, new int[] {TEXT_WIDTH / 4, TEXT_WIDTH - TEXT_WIDTH / 4}));
            b.append(para("", BODY));
        }
        for (Doc.Section s : d.sections) {
            b.append(para(s.title, HEAD));
            for (String p : s.paragraphs) {
                b.append(para(p, BODY));
            }
            for (Doc.Table t : s.tables) {
                if (t.caption != null && !t.caption.isBlank()) {
                    b.append(para(t.caption, BOLD));
                }
                if (t.rows.isEmpty()) {
                    b.append(para(t.emptyNote, BODY));
                    continue;
                }
                b.append(table(t.headers, t.rows, widths(t)));
                b.append(para("", BODY));
            }
            for (Doc.Image im : s.images) {
                b.append(para("[그림] " + im.caption() + " — " + DocRenderer.IMAGE_DIR + "/" + im.fileName() + " (한글 파일에는 그림을 넣지 않습니다)", BODY));
            }
        }
        return b.append("</hs:sec>").toString();
    }

    /** 열 폭 — 가장 긴 글자 수에 비례 (4~40자로 자르고), 합은 본문 폭 */
    static int[] widths(Doc.Table t) {
        int n = t.headers.size();
        double[] len = new double[n];
        for (int c = 0; c < n; c++) {
            len[c] = Math.max(4, weight(t.headers.get(c)));
            for (List<String> r : t.rows) {
                len[c] = Math.max(len[c], Math.min(40, weight(r.get(c))));
            }
        }
        double sum = 0;
        for (double v : len) {
            sum += v;
        }
        int[] w = new int[n];
        int used = 0;
        for (int c = 0; c < n; c++) {
            w[c] = c == n - 1 ? TEXT_WIDTH - used : (int) (TEXT_WIDTH * len[c] / sum);
            used += w[c];
        }
        return w;
    }

    /** 한글·한자는 1, 나머지는 반으로 센 가장 긴 줄의 폭 */
    private static double weight(String s) {
        double best = 0;
        for (String line : s.split("\n", -1)) {
            double v = 0;
            for (char ch : line.toCharArray()) {
                v += ch > 0x2E80 ? 1 : 0.5;
            }
            best = Math.max(best, v);
        }
        return best;
    }

    private String para(String text, int charPr) {
        return "<hp:p id=\"" + (nextId++) + "\" paraPrIDRef=\"" + (charPr == HEAD ? 2 : 0) + "\" styleIDRef=\"0\" pageBreak=\"0\" columnBreak=\"0\" merged=\"0\">"
                + run(text, charPr) + "</hp:p>";
    }

    private static String run(String text, int charPr) {
        if (text == null || text.isEmpty()) {
            return "<hp:run charPrIDRef=\"" + charPr + "\"/>";
        }
        // 줄바꿈은 같은 문단 안의 줄 나눔으로, 탭은 빈칸으로
        String t = esc(text.replace("\r", "").replace('\t', ' ')).replace("\n", "<hp:lineBreak/>");
        return "<hp:run charPrIDRef=\"" + charPr + "\"><hp:t>" + t + "</hp:t></hp:run>";
    }

    private String table(List<String> headers, List<List<String>> rows, int[] widths) {
        int cols = headers.size();
        int rowCnt = rows.size() + 1;
        int rowH = 1700;
        StringBuilder b = new StringBuilder();
        b.append("<hp:p id=\"").append(nextId++).append("\" paraPrIDRef=\"0\" styleIDRef=\"0\" pageBreak=\"0\" columnBreak=\"0\" merged=\"0\">")
                .append("<hp:run charPrIDRef=\"").append(BODY).append("\">")
                .append("<hp:tbl id=\"").append(1000000 + nextId++).append("\" zOrder=\"0\" numberingType=\"TABLE\" textWrap=\"TOP_AND_BOTTOM\" textFlow=\"BOTH_SIDES\"")
                .append(" lock=\"0\" dropcapstyle=\"None\" pageBreak=\"CELL\" repeatHeader=\"1\" rowCnt=\"").append(rowCnt).append("\" colCnt=\"").append(cols)
                .append("\" cellSpacing=\"0\" borderFillIDRef=\"3\" noAdjust=\"0\">")
                .append("<hp:sz width=\"").append(TEXT_WIDTH).append("\" widthRelTo=\"ABSOLUTE\" height=\"").append(rowH * rowCnt)
                .append("\" heightRelTo=\"ABSOLUTE\" protect=\"0\"/>")
                .append("<hp:pos treatAsChar=\"1\" affectLSpacing=\"0\" flowWithText=\"1\" allowOverlap=\"0\" holdAnchorAndSO=\"0\" vertRelTo=\"PARA\"")
                .append(" horzRelTo=\"COLUMN\" vertAlign=\"TOP\" horzAlign=\"LEFT\" vertOffset=\"0\" horzOffset=\"0\"/>")
                .append("<hp:outMargin left=\"0\" right=\"0\" top=\"0\" bottom=\"0\"/>")
                .append("<hp:inMargin left=\"510\" right=\"510\" top=\"141\" bottom=\"141\"/>");
        for (int r = 0; r < rowCnt; r++) {
            List<String> cells = r == 0 ? headers : rows.get(r - 1);
            b.append("<hp:tr>");
            for (int c = 0; c < cols; c++) {
                boolean head = r == 0;
                b.append("<hp:tc name=\"\" header=\"").append(head ? 1 : 0).append("\" hasMargin=\"0\" protect=\"0\" editable=\"0\" dirty=\"0\" borderFillIDRef=\"")
                        .append(head ? 4 : 3).append("\">")
                        .append("<hp:subList id=\"\" textDirection=\"HORIZONTAL\" lineWrap=\"BREAK\" vertAlign=\"CENTER\" linkListIDRef=\"0\" linkListNextIDRef=\"0\"")
                        .append(" textWidth=\"0\" textHeight=\"0\" hasTextRef=\"0\" hasNumRef=\"0\">")
                        .append("<hp:p id=\"").append(nextId++).append("\" paraPrIDRef=\"").append(head ? 3 : 0)
                        .append("\" styleIDRef=\"0\" pageBreak=\"0\" columnBreak=\"0\" merged=\"0\">")
                        .append(run(c < cells.size() ? cells.get(c) : "", head ? CELL_BOLD : CELL)).append("</hp:p>")
                        .append("</hp:subList>")
                        .append("<hp:cellAddr colAddr=\"").append(c).append("\" rowAddr=\"").append(r).append("\"/>")
                        .append("<hp:cellSpan colSpan=\"1\" rowSpan=\"1\"/>")
                        .append("<hp:cellSz width=\"").append(widths[c]).append("\" height=\"").append(rowH).append("\"/>")
                        .append("<hp:cellMargin left=\"510\" right=\"510\" top=\"141\" bottom=\"141\"/>")
                        .append("</hp:tc>");
            }
            b.append("</hp:tr>");
        }
        return b.append("</hp:tbl></hp:run></hp:p>").toString();
    }

    private static final String SEC_PR = "<hp:secPr id=\"\" textDirection=\"HORIZONTAL\" spaceColumns=\"1134\" tabStop=\"8000\" tabStopVal=\"4000\""
            + " tabStopUnit=\"HWPUNIT\" outlineShapeIDRef=\"1\" memoShapeIDRef=\"0\" textVerticalWidthHead=\"0\" masterPageCnt=\"0\">"
            + "<hp:grid lineGrid=\"0\" charGrid=\"0\" wonggojiFormat=\"0\"/>"
            + "<hp:startNum pageStartsOn=\"BOTH\" page=\"0\" pic=\"0\" tbl=\"0\" equation=\"0\"/>"
            + "<hp:visibility hideFirstHeader=\"0\" hideFirstFooter=\"0\" hideFirstMasterPage=\"0\" border=\"SHOW_ALL\" fill=\"SHOW_ALL\""
            + " hideFirstPageNum=\"0\" hideFirstEmptyLine=\"0\" showLineNumber=\"0\"/>"
            + "<hp:lineNumberShape restartType=\"0\" countBy=\"0\" distance=\"0\" startNumber=\"0\"/>"
            + "<hp:pagePr landscape=\"WIDELY\" width=\"59528\" height=\"84188\" gutterType=\"LEFT_ONLY\">"
            + "<hp:margin header=\"2834\" footer=\"2834\" gutter=\"0\" left=\"5669\" right=\"5669\" top=\"4252\" bottom=\"4252\"/></hp:pagePr>"
            + "<hp:footNotePr><hp:autoNumFormat type=\"DIGIT\" userChar=\"\" prefixChar=\"\" suffixChar=\")\" supscript=\"0\"/>"
            + "<hp:noteLine length=\"-1\" type=\"SOLID\" width=\"0.12 mm\" color=\"#000000\"/>"
            + "<hp:noteSpacing betweenNotes=\"283\" belowLine=\"567\" aboveLine=\"850\"/><hp:numbering type=\"CONTINUOUS\" newNum=\"1\"/>"
            + "<hp:placement place=\"EACH_COLUMN\" beneathText=\"0\"/></hp:footNotePr>"
            + "<hp:endNotePr><hp:autoNumFormat type=\"DIGIT\" userChar=\"\" prefixChar=\"\" suffixChar=\")\" supscript=\"0\"/>"
            + "<hp:noteLine length=\"14692344\" type=\"SOLID\" width=\"0.12 mm\" color=\"#000000\"/>"
            + "<hp:noteSpacing betweenNotes=\"0\" belowLine=\"567\" aboveLine=\"850\"/><hp:numbering type=\"CONTINUOUS\" newNum=\"1\"/>"
            + "<hp:placement place=\"END_OF_DOCUMENT\" beneathText=\"0\"/></hp:endNotePr>"
            + pageBorder("BOTH") + pageBorder("EVEN") + pageBorder("ODD")
            + "</hp:secPr><hp:ctrl><hp:colPr id=\"\" type=\"NEWSPAPER\" layout=\"LEFT\" colCount=\"1\" sameSz=\"1\" sameGap=\"0\"/></hp:ctrl>";

    private static String pageBorder(String type) {
        return "<hp:pageBorderFill type=\"" + type + "\" borderFillIDRef=\"1\" textBorder=\"PAPER\" headerInside=\"0\" footerInside=\"0\" fillArea=\"PAPER\">"
                + "<hp:offset left=\"1417\" right=\"1417\" top=\"1417\" bottom=\"1417\"/></hp:pageBorderFill>";
    }

    // ---------------------------------------------------------------- 모양 정의 (header.xml)

    private static String header() {
        StringBuilder b = new StringBuilder(XML).append("<hh:head").append(NS).append(" version=\"1.4\" secCnt=\"1\">")
                .append("<hh:beginNum page=\"1\" footnote=\"1\" endnote=\"1\" pic=\"1\" tbl=\"1\" equation=\"1\"/><hh:refList>");
        String[] langs = {"HANGUL", "LATIN", "HANJA", "JAPANESE", "OTHER", "SYMBOL", "USER"};
        b.append("<hh:fontfaces itemCnt=\"").append(langs.length).append("\">");
        for (String lang : langs) {
            b.append("<hh:fontface lang=\"").append(lang).append("\" fontCnt=\"1\"><hh:font id=\"0\" face=\"맑은 고딕\" type=\"TTF\" isEmbedded=\"0\">")
                    .append("<hh:typeInfo familyType=\"FCAT_GOTHIC\" weight=\"6\" proportion=\"4\" contrast=\"0\" strokeVariation=\"1\" armStyle=\"1\"")
                    .append(" letterform=\"1\" midline=\"1\" xHeight=\"1\"/></hh:font></hh:fontface>");
        }
        b.append("</hh:fontfaces>");
        b.append("<hh:borderFills itemCnt=\"4\">")
                .append(borderFill(1, "NONE", null)).append(borderFill(2, "NONE", "none"))
                .append(borderFill(3, "SOLID", null)).append(borderFill(4, "SOLID", "#E7E9EE"))
                .append("</hh:borderFills>");
        b.append("<hh:charProperties itemCnt=\"6\">")
                .append(charPr(BODY, 1000, false)).append(charPr(TITLE, 1600, true)).append(charPr(HEAD, 1200, true))
                .append(charPr(BOLD, 1000, true)).append(charPr(CELL, 900, false)).append(charPr(CELL_BOLD, 900, true))
                .append("</hh:charProperties>");
        b.append("<hh:tabProperties itemCnt=\"1\"><hh:tabPr id=\"0\" autoTabLeft=\"0\" autoTabRight=\"0\"/></hh:tabProperties>");
        b.append("<hh:numberings itemCnt=\"1\"><hh:numbering id=\"1\" start=\"0\">");
        for (int level = 1; level <= 7; level++) {
            b.append("<hh:paraHead start=\"1\" level=\"").append(level).append("\" align=\"LEFT\" useInstWidth=\"1\" autoIndent=\"1\" widthAdjust=\"0\"")
                    .append(" textOffsetType=\"PERCENT\" textOffset=\"50\" numFormat=\"DIGIT\" charPrIDRef=\"4294967295\" checkable=\"0\">^")
                    .append(level).append(".</hh:paraHead>");
        }
        b.append("</hh:numbering></hh:numberings>");
        // 문단 모양: 0 본문(왼쪽) · 1 제목(가운데, 아래 여백) · 2 구역 제목(위아래 여백) · 3 표 머리(가운데)
        b.append("<hh:paraProperties itemCnt=\"4\">")
                .append(paraPr(0, "LEFT", 0, 0)).append(paraPr(1, "CENTER", 0, 1400)).append(paraPr(2, "LEFT", 1400, 500)).append(paraPr(3, "CENTER", 0, 0))
                .append("</hh:paraProperties>");
        b.append("<hh:styles itemCnt=\"1\"><hh:style id=\"0\" type=\"PARA\" name=\"바탕글\" engName=\"Normal\" paraPrIDRef=\"0\" charPrIDRef=\"0\"")
                .append(" nextStyleIDRef=\"0\" langID=\"1042\" lockForm=\"0\"/></hh:styles>");
        b.append("</hh:refList>")
                .append("<hh:compatibleDocument targetProgram=\"HWP201X\"><hh:layoutCompatibility/></hh:compatibleDocument>")
                .append("<hh:docOption><hh:linkinfo path=\"\" pageInherit=\"0\" footnoteInherit=\"0\"/></hh:docOption>")
                .append("<hh:trackchageConfig flags=\"56\"/></hh:head>");
        return b.toString();
    }

    private static String borderFill(int id, String line, String fill) {
        StringBuilder b = new StringBuilder("<hh:borderFill id=\"" + id + "\" threeD=\"0\" shadow=\"0\" centerLine=\"NONE\" breakCellSeparateLine=\"0\">"
                + "<hh:slash type=\"NONE\" Crooked=\"0\" isCounter=\"0\"/><hh:backSlash type=\"NONE\" Crooked=\"0\" isCounter=\"0\"/>");
        for (String side : new String[] {"left", "right", "top", "bottom"}) {
            b.append("<hh:").append(side).append("Border type=\"").append(line).append("\" width=\"0.12 mm\" color=\"#000000\"/>");
        }
        b.append("<hh:diagonal type=\"SOLID\" width=\"0.1 mm\" color=\"#000000\"/>");
        if (fill != null) {
            b.append("<hc:fillBrush><hc:winBrush faceColor=\"").append(fill).append("\" hatchColor=\"#999999\" alpha=\"0\"/></hc:fillBrush>");
        }
        return b.append("</hh:borderFill>").toString();
    }

    private static String charPr(int id, int height, boolean bold) {
        String seven = " hangul=\"%s\" latin=\"%s\" hanja=\"%s\" japanese=\"%s\" other=\"%s\" symbol=\"%s\" user=\"%s\"/>";
        return "<hh:charPr id=\"" + id + "\" height=\"" + height + "\" textColor=\"#000000\" shadeColor=\"none\" useFontSpace=\"0\" useKerning=\"0\""
                + " symMark=\"NONE\" borderFillIDRef=\"2\">"
                + "<hh:fontRef" + seven.replace("%s", "0") + "<hh:ratio" + seven.replace("%s", "100") + "<hh:spacing" + seven.replace("%s", "0")
                + "<hh:relSz" + seven.replace("%s", "100") + "<hh:offset" + seven.replace("%s", "0")
                + (bold ? "<hh:bold/>" : "")
                + "<hh:underline type=\"NONE\" shape=\"SOLID\" color=\"#000000\"/><hh:strikeout shape=\"NONE\" color=\"#000000\"/>"
                + "<hh:outline type=\"NONE\"/><hh:shadow type=\"NONE\" color=\"#B2B2B2\" offsetX=\"10\" offsetY=\"10\"/></hh:charPr>";
    }

    private static String paraPr(int id, String align, int before, int after) {
        return "<hh:paraPr id=\"" + id + "\" tabPrIDRef=\"0\" condense=\"0\" fontLineHeight=\"0\" snapToGrid=\"1\" suppressLineNumbers=\"0\" checked=\"0\">"
                + "<hh:align horizontal=\"" + align + "\" vertical=\"BASELINE\"/><hh:heading type=\"NONE\" idRef=\"0\" level=\"0\"/>"
                + "<hh:breakSetting breakLatinWord=\"KEEP_WORD\" breakNonLatinWord=\"BREAK_WORD\" widowOrphan=\"0\" keepWithNext=\"0\" keepLines=\"0\""
                + " pageBreakBefore=\"0\" lineWrap=\"BREAK\"/><hh:autoSpacing eAsianEng=\"0\" eAsianNum=\"0\"/>"
                + "<hh:margin><hc:intent value=\"0\" unit=\"HWPUNIT\"/><hc:left value=\"0\" unit=\"HWPUNIT\"/><hc:right value=\"0\" unit=\"HWPUNIT\"/>"
                + "<hc:prev value=\"" + before + "\" unit=\"HWPUNIT\"/><hc:next value=\"" + after + "\" unit=\"HWPUNIT\"/></hh:margin>"
                + "<hh:lineSpacing type=\"PERCENT\" value=\"150\" unit=\"HWPUNIT\"/>"
                + "<hh:border borderFillIDRef=\"2\" offsetLeft=\"0\" offsetRight=\"0\" offsetTop=\"0\" offsetBottom=\"0\" connect=\"0\" ignoreMargin=\"0\"/>"
                + "</hh:paraPr>";
    }

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '"' -> b.append("&quot;");
                default -> {
                    if (ch >= 0x20 || ch == '\n') {
                        b.append(ch);
                    }
                }
            }
        }
        return b.toString();
    }
}
