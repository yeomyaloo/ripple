package com.ripple.deliverable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 회사 워드 양식(docx)에 산출물 내용을 직접 채운다 — 양식의 표지·로고·결재란·글꼴·표 모양은 그대로 둔다.
 *
 * 채우는 방법 (양식에 표시를 넣지 않아도 된다)
 *  1) 표: 양식 표의 머리글이 리플 표의 열과 맞으면, 머리글 아래 행을 리플 값으로 채운다 (행이 모자라면 늘리고 남으면 지운다).
 *  2) 항목 칸: "항목 | 내용" 처럼 이름이 적혀 있고 옆 칸이 빈 곳은, 이름이 맞는 리플 값을 옆 칸에 넣는다.
 *  3) 표시: 양식에 {{제목}} 처럼 적어 둔 곳은 그 이름의 값으로 바꾼다.
 *
 * 이름으로 잇는 어림이라, 무엇을 채웠고 무엇을 못 채웠는지 결과로 돌려준다. 못 맞춘 표와 모르는 표시는 손대지 않는다.
 * 양식에 이미 적힌 값은 덮어쓰지 않는다 (빈 칸만 채운다). AI 를 쓰지 않는다.
 */
public final class TemplateFiller {
    static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final Pattern MARK = Pattern.compile("\\{\\{\\s*([^{}]+?)\\s*\\}\\}");

    /** 채운 결과 */
    public static final class Report {
        public final List<String> tables = new ArrayList<>();        // 채운 표: "양식 '2. 전환 일정' ← 리플 steps (7행)"
        public final List<String> labels = new ArrayList<>();        // 채운 항목 칸: "희망 완료일"
        public final List<String> marks = new ArrayList<>();         // 바꾼 표시: "{{제목}}"
        public final List<String> untouched = new ArrayList<>();     // 못 맞춰 그대로 둔 표
        public final List<String> unknownMarks = new ArrayList<>();  // 모르는 표시
        public final List<String> unmappedColumns = new ArrayList<>();
        public final List<String> adjusted = new ArrayList<>();      // 줄을 넣으면서 함께 맞춘 것 (엑셀: 수식·조건부 서식·차트 범위)
        public int images;

        public String text() {
            StringBuilder b = new StringBuilder();
            b.append("채운 표 ").append(tables.size()).append("개\n");
            tables.forEach(t -> b.append("  ").append(t).append('\n'));
            b.append("채운 항목 칸 ").append(labels.size()).append("개").append(labels.isEmpty() ? "" : ": " + String.join(", ", labels)).append('\n');
            if (!marks.isEmpty()) {
                b.append("바꾼 표시 ").append(marks.size()).append("개: ").append(String.join(", ", marks)).append('\n');
            }
            if (images > 0) {
                b.append("넣은 캡처 ").append(images).append("장\n");
            }
            if (!adjusted.isEmpty()) {
                b.append("함께 맞춘 것\n");
                adjusted.forEach(t -> b.append("  ").append(t).append('\n'));
            }
            if (!unmappedColumns.isEmpty()) {
                b.append("채우지 못한 열 (리플에 맞는 값 없음 — 비워 둠)\n");
                unmappedColumns.forEach(t -> b.append("  ").append(t).append('\n'));
            }
            if (!untouched.isEmpty()) {
                b.append("손대지 않은 표 ").append(untouched.size()).append("개 (리플에 맞는 내용 없음 — 사람이 채움)\n");
                untouched.forEach(t -> b.append("  ").append(t).append('\n'));
            }
            if (!unknownMarks.isEmpty()) {
                b.append("모르는 표시 (그대로 둠): ").append(String.join(", ", unknownMarks)).append('\n');
            }
            return b.toString();
        }
    }

    public record Result(byte[] docx, Report report) {
    }

    private TemplateFiller() {
    }

    /** 양식에 쓸 수 있는 이름들 — {{이름}} 표시와 항목 칸 맞추기에 쓴다. */
    public static Map<String, String> scalars(Doc d) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("문서명", d.title);
        m.put("대상", d.subject);
        d.meta.forEach(x -> m.putIfAbsent(x[0], x[1]));
        for (Doc.Section s : d.sections) {
            for (Doc.Table t : s.tables) {
                // 항목 | 내용 꼴의 표는 항목 이름으로도 찾을 수 있게
                if (t.columnKeys.size() == 2 && t.columnKeys.get(0).equals("item")) {
                    t.rows.forEach(r -> m.putIfAbsent(r.get(0), r.get(1)));
                }
            }
        }
        return m;
    }

    public static Result fill(byte[] template, Doc d) {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(template))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                parts.put(e.getName(), zip.readAllBytes());
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("양식 파일을 읽지 못했습니다: " + e.getMessage());
        }
        byte[] main = parts.get("word/document.xml");
        if (main == null) {
            throw new IllegalArgumentException("워드 양식(docx)이 아닙니다 — word/document.xml 이 없습니다");
        }
        Report report = new Report();
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);   // 외부 개체 차단
            Document xml = f.newDocumentBuilder().parse(new ByteArrayInputStream(main));
            Element body = first(xml.getDocumentElement(), "body");
            if (body == null) {
                throw new IllegalArgumentException("양식 본문을 찾지 못했습니다");
            }
            Map<String, String> scalars = scalars(d);
            Set<String> usedTables = new HashSet<>();
            String heading = "";
            Element evidenceAnchor = null;
            for (Node n : children(body)) {
                if (!(n instanceof Element el)) {
                    continue;
                }
                if (el.getLocalName().equals("p")) {
                    String text = text(el).strip();
                    if (!text.isEmpty() && text.length() <= 60 && !MARK.matcher(text).find()) {
                        heading = text;
                    }
                } else if (el.getLocalName().equals("tbl")) {
                    Doc.Table filled = fillTable(el, heading, d, scalars, usedTables, report);
                    if (filled != null && filled.key.equals("evidence")) {
                        evidenceAnchor = el;
                    }
                }
            }
            // 표시 {{이름}} — 본문 전체 (표 안 포함)
            NodeList ps = body.getElementsByTagNameNS(W, "p");
            for (int i = 0; i < ps.getLength(); i++) {
                replaceMarks((Element) ps.item(i), scalars, report);
            }
            // 캡처 — 양식이 캡처를 요구해 문서에 그림이 있을 때만. 증적 표 바로 뒤(없으면 본문 끝)에 넣는다
            List<Doc.Image> images = new ArrayList<>();
            d.sections.forEach(s -> images.addAll(s.images));
            if (!images.isEmpty()) {
                insertImages(xml, body, evidenceAnchor, images, parts);
                report.images = images.size();
            }
            parts.put("word/document.xml", serialize(xml));
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("양식을 채우지 못했습니다: " + e.getMessage(), e);
        }
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bos)) {
            for (Map.Entry<String, byte[]> e : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
            zip.finish();
            return new Result(bos.toByteArray(), report);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    // ---------------------------------------------------------------- 표

    /** 표 하나를 채운다. 행으로 채운 리플 표를 돌려준다 (항목 칸만 채웠거나 못 맞췄으면 null). */
    private static Doc.Table fillTable(Element tbl, String heading, Doc d, Map<String, String> scalars, Set<String> usedTables, Report report) {
        List<Element> rows = kids(tbl, "tr");
        if (rows.isEmpty()) {
            return null;
        }
        List<String> header = cellTexts(rows.get(0));
        String label = "'" + (heading.isEmpty() ? "(제목 없음)" : heading) + "' 의 표 [" + String.join(", ", header) + "]";

        // (2) 항목 칸: 이름이 적혀 있고 옆 칸이 빈 곳 — 머리글 줄 없이 이름·값이 나란한 표 (표지, 개요)
        boolean labelGrid = true;
        int pairs = 0;
        for (Element r : rows) {
            List<String> cells = cellTexts(r);
            if (cells.isEmpty() || cells.get(0).isBlank()) {
                labelGrid = false;
                break;
            }
            for (int i = 0; i + 1 < cells.size(); i++) {
                if (!placeholderLike(cells.get(i)) && placeholderLike(cells.get(i + 1))) {
                    pairs++;
                }
            }
        }
        // (1) 행 표: 머리글이 리플 표의 열과 맞는가
        Doc.Table best = null;
        Map<String, String> bestMap = Map.of();
        if (header.stream().noneMatch(String::isBlank)) {
            Doc.Section sec = matchSection(heading, d);
            List<Doc.Table> candidates = new ArrayList<>();
            if (sec != null) {
                candidates.addAll(sec.tables);
            }
            d.sections.forEach(s -> s.tables.forEach(t -> {
                if (!candidates.contains(t)) {
                    candidates.add(t);
                }
            }));
            for (Doc.Table t : candidates) {
                if (usedTables.contains(t.key)) {
                    continue;
                }
                Map<String, String> m = new LinkedHashMap<>();
                TemplateReader.mapColumns(header, t).forEach(kv -> m.put(kv[1], kv[0]));
                // 구역 제목까지 맞은 표는 열 2개면 충분, 아니면 절반 넘게 맞아야 한다
                boolean inSection = sec != null && sec.tables.contains(t);
                int need = inSection ? 2 : Math.max(2, (header.size() + 1) / 2 + 1);
                if (m.size() >= need && m.size() > bestMap.size()) {
                    best = t;
                    bestMap = m;
                }
            }
        }
        boolean dataRowsEmpty = rows.size() == 1 || rows.subList(1, rows.size()).stream().allMatch(r -> cellTexts(r).stream().allMatch(TemplateFiller::placeholderLike));
        if (best != null && dataRowsEmpty && !(best.columnKeys.size() == 2 && best.columnKeys.get(0).equals("item") && rows.size() > 2 && labelGrid)) {
            fillRows(tbl, rows, header, best, bestMap);
            usedTables.add(best.key);
            report.tables.add("양식 " + label + " ← 리플 " + best.key + " (" + best.rows.size() + "행)");
            for (String h : header) {
                if (!bestMap.containsKey(h)) {
                    report.unmappedColumns.add("양식 " + label + " 의 열 '" + h + "'");
                }
            }
            return best;
        }
        if (labelGrid && pairs > 0) {
            int filled = 0;
            for (Element r : rows) {
                List<Element> cells = kids(r, "tc");
                for (int i = 0; i + 1 < cells.size(); i++) {
                    String name = text(cells.get(i)).strip();
                    // 이름이 적혀 있고 옆 칸이 비었거나 "…" 같은 자리 표시일 때만 — 이미 적힌 값은 덮어쓰지 않는다
                    if (placeholderLike(name) || !placeholderLike(text(cells.get(i + 1)))) {
                        continue;
                    }
                    String value = lookup(name, scalars);
                    if (value != null) {
                        setCell(cells.get(i + 1), value);
                        report.labels.add(name);
                        filled++;
                    }
                }
            }
            if (filled > 0) {
                return null;
            }
        }
        report.untouched.add("양식 " + label);
        return null;
    }

    /** 빈 칸이거나 "…", "-" 같은 자리 표시 */
    static boolean placeholderLike(String s) {
        return s.isBlank() || s.strip().matches("[.…·\\-–—_ ]+");
    }

    private static Doc.Section matchSection(String heading, Doc d) {
        Doc.Section best = null;
        double bestScore = 0.34;
        for (Doc.Section s : d.sections) {
            double sc = TemplateReader.sectionScore(heading, s);
            if (sc >= bestScore) {
                best = s;
                bestScore = sc;
            }
        }
        return best;
    }

    private static String lookup(String name, Map<String, String> scalars) {
        String best = null;
        double bestScore = 0.6;
        for (Map.Entry<String, String> e : scalars.entrySet()) {
            double sc = TemplateReader.score(name, e.getKey(), List.of());
            if (sc > bestScore) {
                best = e.getValue();
                bestScore = sc;
            }
        }
        return best;
    }

    /** 머리글 아래를 리플 표의 행으로 바꾼다. 둘째 줄이 있으면 그 줄의 모양을 본으로 쓴다. */
    private static void fillRows(Element tbl, List<Element> rows, List<String> header, Doc.Table t, Map<String, String> headerToKey) {
        Element model = rows.size() > 1 ? rows.get(1) : rows.get(0);
        boolean modelIsHeader = rows.size() == 1;
        Node after = rows.get(rows.size() - 1).getNextSibling();
        for (int i = 1; i < rows.size(); i++) {
            tbl.removeChild(rows.get(i));
        }
        for (List<String> data : t.rows) {
            Element row = (Element) model.cloneNode(true);
            if (modelIsHeader) {
                // 머리글 줄을 본으로 쓸 때는 머리글 표시(반복)와 바탕색·굵게를 뺀다
                strip(row, "tblHeader");
                strip(row, "shd");
                strip(row, "b");
                strip(row, "bCs");
            }
            List<Element> cells = kids(row, "tc");
            for (int c = 0; c < cells.size(); c++) {
                String key = c < header.size() ? headerToKey.get(header.get(c)) : null;
                int col = key == null ? -1 : t.columnKeys.indexOf(key);
                setCell(cells.get(c), col < 0 ? "" : data.get(col));
            }
            tbl.insertBefore(row, after);
        }
        if (t.rows.isEmpty()) {
            Element row = (Element) model.cloneNode(true);
            List<Element> cells = kids(row, "tc");
            for (int c = 0; c < cells.size(); c++) {
                setCell(cells.get(c), c == 0 ? t.emptyNote : "");
            }
            tbl.insertBefore(row, after);
        }
    }

    private static void strip(Element root, String local) {
        NodeList l = root.getElementsByTagNameNS(W, local);
        for (int i = l.getLength() - 1; i >= 0; i--) {
            l.item(i).getParentNode().removeChild(l.item(i));
        }
    }

    // ---------------------------------------------------------------- 글자

    /** 칸의 글자를 바꾼다 — 첫 문단·첫 글자 묶음의 모양을 그대로 쓰고, 줄바꿈은 워드 줄바꿈으로. */
    static void setCell(Element tc, String value) {
        List<Element> ps = kids(tc, "p");
        Element p;
        if (ps.isEmpty()) {
            p = tc.getOwnerDocument().createElementNS(W, "w:p");
            tc.appendChild(p);
        } else {
            p = ps.get(0);
            for (int i = 1; i < ps.size(); i++) {
                tc.removeChild(ps.get(i));
            }
        }
        setParagraph(p, value);
    }

    static void setParagraph(Element p, String value) {
        Document doc = p.getOwnerDocument();
        Element model = null;
        for (Node n : children(p)) {
            if (n instanceof Element e && !e.getLocalName().equals("pPr")) {
                if (model == null && e.getLocalName().equals("r")) {
                    model = e;
                }
                p.removeChild(e);
            }
        }
        Element run = doc.createElementNS(W, "w:r");
        if (model != null) {
            Element rpr = first(model, "rPr");
            if (rpr != null) {
                run.appendChild(rpr.cloneNode(true));
            }
        }
        String[] lines = value.replace("\r", "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                run.appendChild(doc.createElementNS(W, "w:br"));
            }
            Element t = doc.createElementNS(W, "w:t");
            t.setAttributeNS("http://www.w3.org/XML/1998/namespace", "xml:space", "preserve");
            t.setTextContent(clean(lines[i]));
            run.appendChild(t);
        }
        p.appendChild(run);
    }

    /** XML 에 못 쓰는 제어문자는 버린다 */
    static String clean(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (ch >= 0x20 || ch == '\t') {
                b.append(ch);
            }
        }
        return b.toString();
    }

    /** 문단 안의 {{이름}} 을 값으로 바꾼다. 워드가 글자를 여러 묶음으로 쪼개 두므로 문단 글자를 합쳐서 본다. */
    private static void replaceMarks(Element p, Map<String, String> scalars, Report report) {
        String whole = text(p);
        Matcher m = MARK.matcher(whole);
        if (!m.find()) {
            return;
        }
        StringBuilder out = new StringBuilder();
        m.reset();
        boolean changed = false;
        while (m.find()) {
            String name = m.group(1);
            String value = scalars.get(name);
            if (value == null) {
                value = lookup(name, scalars);
            }
            if (value == null) {
                report.unknownMarks.add("{{" + name + "}}");
                m.appendReplacement(out, Matcher.quoteReplacement(m.group()));
            } else {
                report.marks.add("{{" + name + "}}");
                m.appendReplacement(out, Matcher.quoteReplacement(value));
                changed = true;
            }
        }
        m.appendTail(out);
        if (changed) {
            setParagraph(p, out.toString());
        }
    }

    // ---------------------------------------------------------------- 그림

    private static void insertImages(Document xml, Element body, Element anchor, List<Doc.Image> images, Map<String, byte[]> parts) throws Exception {
        // 관계 파일과 종류 목록에 그림을 더한다
        String relsName = "word/_rels/document.xml.rels";
        String rels = parts.containsKey(relsName) ? new String(parts.get(relsName), StandardCharsets.UTF_8)
                : "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>";
        StringBuilder add = new StringBuilder();
        StringBuilder frag = new StringBuilder("<root xmlns:w=\"" + W + "\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
                + " xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\""
                + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">");
        for (int i = 0; i < images.size(); i++) {
            Doc.Image im = images.get(i);
            String ext = im.fileName().toLowerCase().endsWith(".png") ? "png" : "jpg";
            String part = "media/ripple-evidence-" + (i + 1) + "." + ext;
            parts.put("word/" + part, im.bytes());
            String rid = "rIdRippleImg" + (i + 1);
            add.append("<Relationship Id=\"").append(rid).append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"")
                    .append(part).append("\"/>");
            frag.append("<w:p><w:r><w:rPr><w:b/></w:rPr><w:t xml:space=\"preserve\">").append(xmlEsc(im.caption())).append("</w:t></w:r></w:p>")
                    .append(DocRenderer.picture(im, 9000 + i, rid, 5_700_000L, 7_500_000L));
        }
        frag.append("</root>");
        parts.put(relsName, rels.replace("</Relationships>", add + "</Relationships>").getBytes(StandardCharsets.UTF_8));
        String ct = new String(parts.get("[Content_Types].xml"), StandardCharsets.UTF_8);
        for (String[] e : new String[][] {{"png", "image/png"}, {"jpg", "image/jpeg"}}) {
            if (!ct.contains("Extension=\"" + e[0] + "\"")) {
                ct = ct.replace("</Types>", "<Default Extension=\"" + e[0] + "\" ContentType=\"" + e[1] + "\"/></Types>");
            }
        }
        parts.put("[Content_Types].xml", ct.getBytes(StandardCharsets.UTF_8));

        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        Document fd = f.newDocumentBuilder().parse(new ByteArrayInputStream(frag.toString().getBytes(StandardCharsets.UTF_8)));
        Node before = anchor != null ? anchor.getNextSibling() : first(body, "sectPr");
        for (Node n : children(fd.getDocumentElement())) {
            body.insertBefore(xml.importNode(n, true), before);
        }
    }

    private static String xmlEsc(String s) {
        return clean(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ---------------------------------------------------------------- XML 도우미

    static List<Node> children(Node n) {
        List<Node> out = new ArrayList<>();
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
            out.add(c);
        }
        return out;
    }

    static List<Element> kids(Element parent, String local) {
        List<Element> out = new ArrayList<>();
        for (Node c : children(parent)) {
            if (c instanceof Element e && W.equals(e.getNamespaceURI()) && e.getLocalName().equals(local)) {
                out.add(e);
            }
        }
        return out;
    }

    static Element first(Element parent, String local) {
        List<Element> k = kids(parent, local);
        return k.isEmpty() ? null : k.get(0);
    }

    static String text(Element e) {
        StringBuilder b = new StringBuilder();
        NodeList ts = e.getElementsByTagNameNS(W, "t");
        for (int i = 0; i < ts.getLength(); i++) {
            b.append(ts.item(i).getTextContent());
        }
        return b.toString();
    }

    private static List<String> cellTexts(Element row) {
        List<String> out = new ArrayList<>();
        kids(row, "tc").forEach(c -> out.add(text(c).strip()));
        return out;
    }

    static byte[] serialize(Document xml) throws Exception {
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        t.setOutputProperty(OutputKeys.STANDALONE, "yes");
        StringWriter w = new StringWriter();
        t.transform(new DOMSource(xml), new StreamResult(w));
        return w.toString().getBytes(StandardCharsets.UTF_8);
    }
}
