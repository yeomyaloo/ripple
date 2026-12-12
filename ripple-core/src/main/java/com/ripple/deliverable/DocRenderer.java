package com.ripple.deliverable;

import com.ripple.util.XlsxWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 산출물(Doc)을 파일로 — 엑셀(xlsx)·워드(docx)·마크다운(md). 외부 라이브러리 없이 쓴다.
 * 세 형식 모두 같은 Doc 을 그리므로 내용은 같고 모양만 다르다.
 */
public final class DocRenderer {
    public static final List<String> FORMATS = List.of("xlsx", "docx", "md");

    private DocRenderer() {
    }

    public static byte[] render(Doc d, String format) {
        return switch (format) {
            case "xlsx" -> xlsx(d);
            case "docx" -> docx(d);
            case "md" -> markdown(d).getBytes(StandardCharsets.UTF_8);
            default -> throw new IllegalArgumentException("지원하지 않는 형식: " + format + " (가능: " + String.join(", ", FORMATS) + ")");
        };
    }

    public static String contentType(String format) {
        return switch (format) {
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            default -> "text/markdown; charset=utf-8";
        };
    }

    // ---------------------------------------------------------------- 마크다운

    public static String markdown(Doc d) {
        StringBuilder b = new StringBuilder("# ").append(d.heading()).append("\n\n");
        if (!d.meta.isEmpty()) {
            b.append("| 항목 | 내용 |\n|---|---|\n");
            for (String[] m : d.meta) {
                b.append("| ").append(cell(m[0])).append(" | ").append(cell(m[1])).append(" |\n");
            }
            b.append('\n');
        }
        for (Doc.Section s : d.sections) {
            b.append("## ").append(s.title).append("\n\n");
            for (String p : s.paragraphs) {
                b.append(p).append("\n\n");
            }
            for (Doc.Table t : s.tables) {
                if (t.caption != null && !t.caption.isBlank()) {
                    b.append("**").append(t.caption).append("**\n\n");
                }
                if (t.rows.isEmpty()) {
                    b.append(t.emptyNote).append("\n\n");
                    continue;
                }
                b.append('|');
                t.headers.forEach(h -> b.append(' ').append(cell(h)).append(" |"));
                b.append("\n|");
                t.headers.forEach(h -> b.append("---|"));
                b.append('\n');
                for (List<String> r : t.rows) {
                    b.append('|');
                    r.forEach(c -> b.append(' ').append(cell(c)).append(" |"));
                    b.append('\n');
                }
                b.append('\n');
            }
        }
        return b.toString();
    }

    private static String cell(String s) {
        return s.replace("|", "\\|").replace("\r", "").replace("\n", "<br>");
    }

    // ---------------------------------------------------------------- 엑셀

    public static byte[] xlsx(Doc d) {
        XlsxWriter w = new XlsxWriter();
        XlsxWriter.Sheet cover = w.sheet("표지").widths(22, 90);
        cover.styled(XlsxWriter.TITLE, d.heading());
        cover.blank();
        cover.styled(XlsxWriter.HEADER, "항목", "내용");
        for (String[] m : d.meta) {
            cover.styled(XlsxWriter.WRAP, m[0], m[1]);
        }
        Set<String> used = new HashSet<>(Set.of("표지"));
        for (Doc.Section s : d.sections) {
            XlsxWriter.Sheet sh = w.sheet(sheetName(s.title, used));
            int cols = s.tables.stream().mapToInt(t -> t.headers.size()).max().orElse(1);
            sh.widths(widths(s, cols));
            sh.styled(XlsxWriter.TITLE, s.title);
            for (String p : s.paragraphs) {
                sh.styled(XlsxWriter.WRAP, p);
            }
            for (Doc.Table t : s.tables) {
                sh.blank();
                if (t.caption != null && !t.caption.isBlank()) {
                    sh.styled(XlsxWriter.HEADER, t.caption);
                }
                if (t.rows.isEmpty()) {
                    sh.row(t.emptyNote);
                    continue;
                }
                sh.styled(XlsxWriter.HEADER, t.headers.toArray());
                for (List<String> r : t.rows) {
                    sh.styled(XlsxWriter.WRAP, r.toArray());
                }
            }
        }
        return w.toBytes();
    }

    /** 엑셀 시트 이름 규칙: 31자 이하, \ / ? * [ ] : 금지, 중복 금지. */
    static String sheetName(String title, Set<String> used) {
        String base = title.replaceAll("[\\\\/?*\\[\\]:]", " ").strip();
        if (base.isEmpty()) {
            base = "시트";
        }
        if (base.length() > 28) {
            base = base.substring(0, 28);
        }
        String name = base;
        for (int i = 2; !used.add(name); i++) {
            name = base + " " + i;
        }
        return name;
    }

    private static double[] widths(Doc.Section s, int cols) {
        double[] w = new double[cols];
        java.util.Arrays.fill(w, 14);
        for (Doc.Table t : s.tables) {
            for (int c = 0; c < t.headers.size(); c++) {
                int longest = t.headers.get(c).length();
                for (List<String> r : t.rows) {
                    longest = Math.max(longest, r.get(c).length());
                }
                // 한글은 폭이 넓다 — 글자 수의 1.7배, 12 ~ 60 사이
                w[c] = Math.max(w[c], Math.min(60, Math.max(12, longest * 1.7)));
            }
        }
        return w;
    }

    // ---------------------------------------------------------------- 워드

    public static byte[] docx(Doc d) {
        StringBuilder body = new StringBuilder();
        body.append(para(d.heading(), 36, true));
        if (!d.meta.isEmpty()) {
            StringBuilder t = new StringBuilder(tableOpen());
            t.append(tableRow(List.of("항목", "내용"), true));
            for (String[] m : d.meta) {
                t.append(tableRow(List.of(m[0], m[1]), false));
            }
            body.append(t).append("</w:tbl>").append(para("", 20, false));
        }
        for (Doc.Section s : d.sections) {
            body.append(para(s.title, 28, true));
            for (String p : s.paragraphs) {
                body.append(para(p, 20, false));
            }
            for (Doc.Table t : s.tables) {
                if (t.caption != null && !t.caption.isBlank()) {
                    body.append(para(t.caption, 21, true));
                }
                if (t.rows.isEmpty()) {
                    body.append(para(t.emptyNote, 20, false));
                    continue;
                }
                StringBuilder x = new StringBuilder(tableOpen());
                x.append(tableRow(t.headers, true));
                for (List<String> r : t.rows) {
                    x.append(tableRow(r, false));
                }
                body.append(x).append("</w:tbl>").append(para("", 20, false));
            }
        }
        String document = XML + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" + body
                // 가로 A4, 여백 2cm — 표가 넓은 산출물이라 가로로 둔다
                + "<w:sectPr><w:pgSz w:w=\"16838\" w:h=\"11906\" w:orient=\"landscape\"/>"
                + "<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>"
                + "</w:sectPr></w:body></w:document>";
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bos)) {
            put(zip, "[Content_Types].xml", XML + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                    + "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>"
                    + "</Types>");
            put(zip, "_rels/.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                    + "</Relationships>");
            put(zip, "word/_rels/document.xml.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                    + "</Relationships>");
            put(zip, "word/styles.xml", XML + "<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:docDefaults>"
                    + "<w:rPrDefault><w:rPr><w:rFonts w:ascii=\"맑은 고딕\" w:hAnsi=\"맑은 고딕\" w:eastAsia=\"맑은 고딕\" w:cs=\"맑은 고딕\"/>"
                    + "<w:sz w:val=\"20\"/><w:szCs w:val=\"20\"/><w:lang w:val=\"en-US\" w:eastAsia=\"ko-KR\"/></w:rPr></w:rPrDefault>"
                    + "<w:pPrDefault><w:pPr><w:spacing w:after=\"80\"/></w:pPr></w:pPrDefault></w:docDefaults></w:styles>");
            put(zip, "word/document.xml", document);
            zip.finish();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";

    private static void put(ZipOutputStream zip, String name, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    /** 문단 하나. 줄바꿈은 워드 줄바꿈으로. size 는 반 포인트(20 = 10pt). */
    private static String para(String text, int size, boolean bold) {
        return "<w:p>" + (bold ? "<w:pPr><w:spacing w:before=\"160\" w:after=\"80\"/></w:pPr>" : "") + runs(text, size, bold) + "</w:p>";
    }

    private static String runs(String text, int size, boolean bold) {
        StringBuilder b = new StringBuilder();
        String[] lines = text.replace("\r", "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            b.append("<w:r><w:rPr>").append(bold ? "<w:b/>" : "").append("<w:sz w:val=\"").append(size).append("\"/><w:szCs w:val=\"")
                    .append(size).append("\"/></w:rPr>").append(i > 0 ? "<w:br/>" : "").append("<w:t xml:space=\"preserve\">")
                    .append(esc(lines[i])).append("</w:t></w:r>");
        }
        return b.toString();
    }

    private static String tableOpen() {
        String border = " w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"999999\"/>";
        return "<w:tbl><w:tblPr><w:tblW w:w=\"5000\" w:type=\"pct\"/><w:tblBorders><w:top" + border + "<w:left" + border + "<w:bottom" + border
                + "<w:right" + border + "<w:insideH" + border + "<w:insideV" + border + "</w:tblBorders>"
                + "<w:tblCellMar><w:left w:w=\"80\" w:type=\"dxa\"/><w:right w:w=\"80\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr>";
    }

    private static String tableRow(List<String> cells, boolean header) {
        StringBuilder b = new StringBuilder("<w:tr>").append(header ? "<w:trPr><w:tblHeader/></w:trPr>" : "");
        for (String c : cells) {
            b.append("<w:tc><w:tcPr>").append(header ? "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F2F4F6\"/>" : "").append("</w:tcPr><w:p>")
                    .append(runs(c, 18, header)).append("</w:p></w:tc>");
        }
        return b.append("</w:tr>").toString();
    }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                default -> {
                    // XML 1.0 에 못 쓰는 제어문자는 버린다
                    if (ch >= 0x20 || ch == '\t') {
                        b.append(ch);
                    }
                }
            }
        }
        return b.toString();
    }
}
