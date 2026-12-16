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
    public static final List<String> FORMATS = List.of("xlsx", "docx", "hwpx", "pdf", "md");

    private DocRenderer() {
    }

    public static byte[] render(Doc d, String format) {
        return switch (format) {
            case "xlsx" -> xlsx(d);
            case "docx" -> docx(d);
            case "md" -> markdown(d).getBytes(StandardCharsets.UTF_8);
            case "hwpx" -> HwpxWriter.write(d);
            case "pdf" -> pdf(d);
            default -> throw new IllegalArgumentException("지원하지 않는 형식: " + format + " (가능: " + String.join(", ", FORMATS) + ")");
        };
    }

    public static String contentType(String format) {
        return switch (format) {
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "hwpx" -> "application/hwp+zip";
            case "pdf" -> "application/pdf";
            default -> "text/markdown; charset=utf-8";
        };
    }

    // ---------------------------------------------------------------- PDF (이 PC 의 Edge·Chrome 으로 인쇄)

    /** 가로 A4 PDF — 같은 내용을 HTML 로 그려 이 PC 의 브라우저(Edge·Chrome)로 인쇄한다. 브라우저가 없으면 사유와 함께 거부한다. */
    public static byte[] pdf(Doc d) {
        try {
            byte[] b = com.ripple.web.PdfRenderer.renderHtml(html(d));
            if (b == null) {
                throw new IllegalStateException("PDF 를 만들 브라우저(Edge·Chrome)를 찾지 못했습니다 — 워드(.docx)로 받아 'PDF 로 저장' 하거나, "
                        + "환경변수 RIPPLE_BROWSER 에 브라우저 실행 파일 경로를 적으세요");
            }
            return b;
        } catch (IOException e) {
            throw new IllegalStateException("PDF 를 만들지 못했습니다 — " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("PDF 만들기가 중단되었습니다");
        }
    }

    /** 인쇄용 HTML — 그림은 파일 안에 넣는다 (바깥 파일·주소를 부르지 않는다). */
    public static String html(Doc d) {
        StringBuilder b = new StringBuilder("<!DOCTYPE html><html lang=\"ko\"><head><meta charset=\"utf-8\"><title>").append(hesc(d.heading())).append("</title><style>")
                .append("@page{size:A4 landscape;margin:14mm 12mm}")
                .append("body{font-family:'Malgun Gothic','맑은 고딕','Apple SD Gothic Neo','Noto Sans CJK KR','NanumGothic',sans-serif;font-size:10pt;line-height:1.5;color:#000;margin:0}")
                .append("h1{font-size:17pt;margin:0 0 10pt}h2{font-size:12.5pt;margin:16pt 0 6pt;break-after:avoid}")
                .append("p{margin:0 0 5pt;white-space:pre-wrap}p.cap{font-weight:700;margin-top:8pt;break-after:avoid}")
                .append("table{border-collapse:collapse;width:100%;margin:0 0 10pt;font-size:9pt}")
                .append("th,td{border:.6pt solid #444;padding:3pt 5pt;vertical-align:top;text-align:left;white-space:pre-wrap;overflow-wrap:anywhere;tab-size:4}")
                .append("th{background:#e7e9ee;text-align:center}thead{display:table-header-group}tr{break-inside:avoid}")
                .append("table.kv th:first-child,table.kv td:first-child{width:24%}")
                .append("table.meta{width:60%}table.meta td:first-child{width:28%;background:#f3f4f7;font-weight:700}")
                .append("figure{margin:6pt 0 10pt;break-inside:avoid}figure img{max-width:100%;max-height:150mm;border:.6pt solid #888}figcaption{font-size:9pt}")
                .append("</style></head><body><h1>").append(hesc(d.heading())).append("</h1>");
        if (!d.meta.isEmpty()) {
            b.append("<table class=\"meta\"><tbody>");
            for (String[] m : d.meta) {
                b.append("<tr><td>").append(hesc(m[0])).append("</td><td>").append(hesc(m[1])).append("</td></tr>");
            }
            b.append("</tbody></table>");
        }
        for (Doc.Section s : d.sections) {
            b.append("<h2>").append(hesc(s.title)).append("</h2>");
            for (String p : s.paragraphs) {
                b.append("<p>").append(hesc(p)).append("</p>");
            }
            for (Doc.Table t : s.tables) {
                if (t.caption != null && !t.caption.isBlank()) {
                    b.append("<p class=\"cap\">").append(hesc(t.caption)).append("</p>");
                }
                if (t.rows.isEmpty()) {
                    b.append("<p>").append(hesc(t.emptyNote)).append("</p>");
                    continue;
                }
                b.append(t.headers.size() == 2 ? "<table class=\"kv\"><thead><tr>" : "<table><thead><tr>");
                t.headers.forEach(h -> b.append("<th>").append(hesc(h)).append("</th>"));
                b.append("</tr></thead><tbody>");
                for (List<String> r : t.rows) {
                    b.append("<tr>");
                    r.forEach(c -> b.append("<td>").append(hesc(c)).append("</td>"));
                    b.append("</tr>");
                }
                b.append("</tbody></table>");
            }
            for (Doc.Image im : s.images) {
                String mime = im.fileName().toLowerCase().endsWith(".jpg") || im.fileName().toLowerCase().endsWith(".jpeg") ? "image/jpeg" : "image/png";
                b.append("<figure><img alt=\"\" src=\"data:").append(mime).append(";base64,").append(java.util.Base64.getEncoder().encodeToString(im.bytes()))
                        .append("\"><figcaption>").append(hesc(im.caption())).append("</figcaption></figure>");
            }
        }
        return b.append("</body></html>").toString();
    }

    private static String hesc(String s) {
        // esc 는 줄바꿈을 버린다(워드는 줄을 따로 나눠 쓴다) — 여기서는 줄바꿈을 살려야 코드·여러 줄 칸이 그대로 보인다
        StringBuilder b = new StringBuilder();
        String[] lines = (s == null ? "" : s).replace("\r", "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            b.append(i == 0 ? "" : "\n").append(esc(lines[i]).replace("\"", "&quot;"));
        }
        return b.toString();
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
            for (Doc.Image im : s.images) {
                b.append("![").append(cell(im.caption())).append("](").append(IMAGE_DIR).append('/').append(im.fileName()).append(")\n\n");
            }
        }
        return b.toString();
    }

    /** 마크다운이 그림을 찾는 폴더 — 문서 옆에 이 이름으로 그림을 함께 둔다 */
    public static final String IMAGE_DIR = "증적";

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
            if (!s.images.isEmpty()) {
                sh.blank();
                sh.styled(XlsxWriter.HEADER, "그림 " + s.images.size() + "장 — 엑셀에는 넣지 않습니다. 워드 파일에서 보거나 " + IMAGE_DIR + " 폴더의 파일을 여세요");
                for (Doc.Image im : s.images) {
                    sh.row(im.caption(), im.fileName());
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
        List<Doc.Image> media = new java.util.ArrayList<>();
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
            body.append(heading(s.title));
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
            for (Doc.Image im : s.images) {
                media.add(im);
                body.append(para(im.caption(), 20, true)).append(picture(im, media.size(), "rIdImg" + media.size(), 9_250_000L, 5_400_000L));
            }
        }
        String document = XML + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
                + " xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\""
                + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""
                + " xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><w:body>" + body
                // 가로 A4, 여백 2cm — 표가 넓은 산출물이라 가로로 둔다
                + "<w:sectPr><w:pgSz w:w=\"16838\" w:h=\"11906\" w:orient=\"landscape\"/>"
                + "<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>"
                + "</w:sectPr></w:body></w:document>";
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bos)) {
            put(zip, "[Content_Types].xml", XML + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Default Extension=\"png\" ContentType=\"image/png\"/>"
                    + "<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>"
                    + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                    + "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>"
                    + "</Types>");
            put(zip, "_rels/.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                    + "</Relationships>");
            put(zip, "word/_rels/document.xml.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                    + imageRels(media) + "</Relationships>");
            for (int i = 0; i < media.size(); i++) {
                zip.putNextEntry(new ZipEntry("word/media/image" + (i + 1) + ext(media.get(i))));
                zip.write(media.get(i).bytes());
                zip.closeEntry();
            }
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

    private static String ext(Doc.Image im) {
        return im.fileName().toLowerCase().endsWith(".png") ? ".png" : ".jpg";
    }

    private static String imageRels(List<Doc.Image> media) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < media.size(); i++) {
            b.append("<Relationship Id=\"rIdImg").append(i + 1)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/image")
                    .append(i + 1).append(ext(media.get(i))).append("\"/>");
        }
        return b.toString();
    }

    /** 그림 한 장 — 쪽 너비(가로 A4 본문 약 25.7cm)에 맞춰 줄이고, 세로가 너무 길면 한 쪽 높이로 줄인다. 단위 EMU (1픽셀 = 9525). */
    static String picture(Doc.Image im, int n, String relId, long maxW, long maxH) {
        long w = im.width() * 9525L;
        long h = im.height() * 9525L;
        double scale = Math.min(1.0, Math.min((double) maxW / w, (double) maxH / h));
        long cx = Math.max(1, Math.round(w * scale));
        long cy = Math.max(1, Math.round(h * scale));
        String name = esc(im.fileName());
        return "<w:p><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"" + cx + "\" cy=\"" + cy + "\"/>"
                + "<wp:docPr id=\"" + n + "\" name=\"" + name + "\"/><a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
                + "<pic:pic><pic:nvPicPr><pic:cNvPr id=\"" + n + "\" name=\"" + name + "\"/><pic:cNvPicPr/></pic:nvPicPr>"
                + "<pic:blipFill><a:blip r:embed=\"" + relId + "\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>"
                + "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"" + cx + "\" cy=\"" + cy + "\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>"
                + "<a:ln w=\"6350\"><a:solidFill><a:srgbClr val=\"999999\"/></a:solidFill></a:ln></pic:spPr>"
                + "</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>";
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

    /** 구역 제목 — 개요 수준 1 로 표시해 워드 탐색 창에 나오고, 리플이 다시 읽을 때도 제목으로 알아본다. */
    private static String heading(String text) {
        return "<w:p><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"80\"/><w:outlineLvl w:val=\"0\"/></w:pPr>" + runs(text, 28, true) + "</w:p>";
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
