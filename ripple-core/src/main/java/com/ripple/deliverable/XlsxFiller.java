package com.ripple.deliverable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * 엑셀 템플릿(.xlsx)에 직접 채운다 — 시트·서식·열 너비·결재란은 그대로 두고 값만 넣는다.
 *
 * 채우는 곳은 워드 템플릿과 같다.
 *  - 행 표   : 머리글 줄이 리플 표의 열과 맞으면 그 아래를 리플 표의 행으로 채운다. 머리글 바로 아래 줄의 서식을 본으로 쓴다
 *  - 항목 칸 : 이름이 적혀 있고 오른쪽 칸이 비어 있으면 그 이름의 값을 넣는다 (표지·개요)
 *  - 표시    : {{이름}} 을 값으로 바꾼다
 * 맞는 내용이 없는 표와 열은 건드리지 않고 무엇을 못 채웠는지 돌려준다. 이미 값이 적힌 칸은 덮어쓰지 않는다.
 *
 * 줄이 모자라면 아래 내용을 밀어 내리고 줄을 넣는다. 병합 칸은 같이 내리지만 **수식의 범위는 고치지 못한다** —
 * 밀린 줄에 수식이 있으면 그렇다고 알린다. 차트·피벗·조건부 서식의 범위도 고치지 않는다.
 */
public final class XlsxFiller {
    private static final String NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final Pattern MARK = Pattern.compile("\\{\\{\\s*([^{}]+?)\\s*\\}\\}");
    private static final Pattern REF = Pattern.compile("^([A-Z]+)(\\d+)$");

    public record Result(byte[] xlsx, TemplateFiller.Report report) {
    }

    private XlsxFiller() {
    }

    public static Result fill(byte[] template, Doc d) {
        try {
            Map<String, byte[]> parts = new LinkedHashMap<>();
            try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(template))) {
                for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                    parts.put(e.getName(), zip.readAllBytes());
                }
            }
            if (!parts.containsKey("xl/workbook.xml")) {
                throw new IllegalArgumentException("엑셀 파일(.xlsx)이 아닙니다");
            }
            List<String> shared = sharedStrings(parts.get("xl/sharedStrings.xml"));
            Map<String, String> scalars = TemplateFiller.scalars(d);
            TemplateFiller.Report report = new TemplateFiller.Report();
            Set<String> used = new java.util.LinkedHashSet<>();
            boolean shiftedFormula = false;
            for (Map.Entry<String, String> sh : sheets(parts).entrySet()) {
                byte[] raw = parts.get(sh.getValue());
                if (raw == null) {
                    continue;
                }
                Document xml = parse(raw);
                Sheet sheet = new Sheet(xml, shared, sh.getKey());
                shiftedFormula |= sheet.fill(d, scalars, used, report);
                parts.put(sh.getValue(), TemplateFiller.serialize(xml));
            }
            if (shiftedFormula) {
                report.unmappedColumns.add("줄을 밀어 내린 곳에 수식이 있습니다 — 합계 같은 수식의 범위를 확인하세요 (리플은 수식을 고치지 않습니다)");
            }
            dropCalcChain(parts);
            try (ByteArrayOutputStream bos = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bos)) {
                for (Map.Entry<String, byte[]> e : parts.entrySet()) {
                    zip.putNextEntry(new ZipEntry(e.getKey()));
                    zip.write(e.getValue());
                    zip.closeEntry();
                }
                zip.finish();
                return new Result(bos.toByteArray(), report);
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("엑셀 템플릿을 채우지 못했습니다: " + e.getMessage(), e);
        }
    }

    // ---------------------------------------------------------------- 시트 하나

    private static final class Sheet {
        final Document xml;
        final List<String> shared;
        final String name;
        final Element data;
        /** 줄 번호 → row 요소 */
        final TreeMap<Integer, Element> rows = new TreeMap<>();

        Sheet(Document xml, List<String> shared, String name) {
            this.xml = xml;
            this.shared = shared;
            this.name = name;
            this.data = (Element) xml.getElementsByTagNameNS(NS, "sheetData").item(0);
            if (data != null) {
                for (Element r : kids(data, "row")) {
                    rows.put(Integer.parseInt(r.getAttribute("r")), r);
                }
            }
        }

        /** 채운다. 수식이 있는 줄을 밀어 내렸으면 true. */
        boolean fill(Doc d, Map<String, String> scalars, Set<String> used, TemplateFiller.Report report) {
            if (data == null) {
                return false;
            }
            boolean shiftedFormula = false;
            Doc.Section sec = matchSection(name, d);
            Set<Integer> tableRows = new java.util.HashSet<>();
            Integer rn = rows.isEmpty() ? null : rows.firstKey();
            while (rn != null) {
                TreeMap<Integer, String> header = texts(rn);
                header.values().removeIf(TemplateFiller::placeholderLike);
                Doc.Table best = null;
                Map<String, String> bestMap = Map.of();
                if (header.size() >= 2) {
                    List<String> labels = new ArrayList<>(header.values());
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
                        if (used.contains(t.key)) {
                            continue;
                        }
                        Map<String, String> m = new LinkedHashMap<>();
                        TemplateReader.mapColumns(labels, t).forEach(kv -> m.put(kv[1], kv[0]));
                        boolean inSection = sec != null && sec.tables.contains(t);
                        int need = inSection ? 2 : Math.max(2, (labels.size() + 1) / 2 + 1);
                        if (m.size() >= need && m.size() > bestMap.size()) {
                            best = t;
                            bestMap = m;
                        }
                    }
                }
                // 머리글 아래에 이미 값이 적혀 있으면 채우지 않는다 — 덮어쓰지 않는다
                if (best != null && blankBelow(rn, header.keySet())) {
                    String label = "시트 '" + name + "' " + rn + "행의 표 [" + String.join(", ", header.values()) + "]";
                    // 본으로 쓸 줄의 서식은 줄을 밀기 전에 읽어 둔다
                    Element model = rows.get(rn + 1);
                    Map<Integer, String> styles = new LinkedHashMap<>();
                    if (model != null) {
                        for (Element c : kids(model, "c")) {
                            styles.put(col(c.getAttribute("r")), c.getAttribute("s"));
                        }
                    }
                    String height = model == null ? "" : model.getAttribute("ht");
                    int room = roomBelow(rn);
                    if (best.rows.size() > room) {
                        shiftedFormula |= shift(rn + room, best.rows.size() - room);
                    }
                    for (int i = 0; i < best.rows.size(); i++) {
                        Element row = row(rn + 1 + i);
                        if (!height.isBlank() && !row.hasAttribute("ht")) {
                            row.setAttribute("ht", height);
                            row.setAttribute("customHeight", "1");
                        }
                        // 서식만 있는 칸도 본 줄과 같게 — 테두리가 끊기지 않게
                        for (Map.Entry<Integer, String> st : styles.entrySet()) {
                            Element c = cell(row, rn + 1 + i, st.getKey());
                            if (!st.getValue().isBlank()) {
                                c.setAttribute("s", st.getValue());
                            }
                        }
                        for (Map.Entry<Integer, String> h : header.entrySet()) {
                            String key = bestMap.get(h.getValue());
                            if (key == null) {
                                continue;
                            }
                            set(cell(row, rn + 1 + i, h.getKey()), best.rows.get(i).get(best.columnKeys.indexOf(key)));
                        }
                        tableRows.add(rn + 1 + i);
                    }
                    tableRows.add(rn);
                    used.add(best.key);
                    report.tables.add("양식 " + label + " ← 리플 " + best.key + " (" + best.rows.size() + "행)");
                    for (String h : header.values()) {
                        if (!bestMap.containsKey(h)) {
                            report.unmappedColumns.add("양식 " + label + " 의 열 '" + h + "'");
                        }
                    }
                    rn = rows.higherKey(rn + Math.max(best.rows.size(), 0));
                    continue;
                }
                if (best == null && header.size() >= 3 && looksLikeHeader(rn, header)) {
                    report.untouched.add("양식 시트 '" + name + "' " + rn + "행의 표 [" + String.join(", ", header.values()) + "]");
                    tableRows.add(rn);
                }
                rn = rows.higherKey(rn);
            }
            // 항목 칸과 {{표시}}
            for (Map.Entry<Integer, Element> e : rows.entrySet()) {
                if (tableRows.contains(e.getKey())) {
                    continue;
                }
                List<Element> cells = kids(e.getValue(), "c");
                TreeMap<Integer, Element> byCol = new TreeMap<>();
                cells.forEach(c -> byCol.put(col(c.getAttribute("r")), c));
                for (Element c : cells) {
                    String t = text(c);
                    if (t.isBlank()) {
                        continue;
                    }
                    Matcher m = MARK.matcher(t);
                    if (m.find()) {
                        StringBuilder b = new StringBuilder();
                        m.reset();
                        while (m.find()) {
                            String v = lookup(m.group(1), scalars);
                            if (v == null) {
                                report.unknownMarks.add(m.group());
                                m.appendReplacement(b, Matcher.quoteReplacement(m.group()));
                            } else {
                                report.marks.add(m.group());
                                m.appendReplacement(b, Matcher.quoteReplacement(v));
                            }
                        }
                        m.appendTail(b);
                        set(c, b.toString());
                        continue;
                    }
                    int next = mergeEnd(e.getKey(), col(c.getAttribute("r"))) + 1;
                    Element right = byCol.get(next);
                    if (TemplateFiller.placeholderLike(t) || (right != null && !TemplateFiller.placeholderLike(text(right)))) {
                        continue;
                    }
                    // 오른쪽 칸이 아예 없으면(서식도 없는 빈 곳) 항목 칸으로 보지 않는다 — 제목 줄에 값을 끼워 넣지 않게
                    if (right == null) {
                        continue;
                    }
                    String v = lookup(t.strip(), scalars);
                    if (v != null) {
                        set(right, v);
                        report.labels.add(t.strip());
                    }
                }
            }
            Node dim = xml.getElementsByTagNameNS(NS, "dimension").item(0);
            if (dim != null) {
                dim.getParentNode().removeChild(dim);
            }
            return shiftedFormula;
        }

        /** 머리글처럼 보이는가 — 아래 줄이 비어 있는, 글자 칸이 나란한 줄. */
        private boolean looksLikeHeader(int rn, TreeMap<Integer, String> header) {
            Integer prev = null;
            for (Integer c : header.keySet()) {
                if (prev != null && c - prev > 1) {
                    return false;
                }
                prev = c;
            }
            return blankBelow(rn, header.keySet());
        }

        /** 머리글 바로 아래 줄의 그 열들이 비어 있는가 (줄이 없어도 빈 것). */
        private boolean blankBelow(int rn, Set<Integer> cols) {
            TreeMap<Integer, String> below = texts(rn + 1);
            for (Integer c : cols) {
                if (!TemplateFiller.placeholderLike(below.getOrDefault(c, ""))) {
                    return false;
                }
            }
            return true;
        }

        /** 머리글 아래로 글자가 없는 줄이 몇 줄 이어지는가. 아래에 아무것도 없으면 넉넉한 수. */
        private int roomBelow(int rn) {
            Integer next = rows.higherKey(rn);
            while (next != null) {
                if (texts(next).values().stream().anyMatch(v -> !TemplateFiller.placeholderLike(v))) {
                    return next - rn - 1;
                }
                next = rows.higherKey(next);
            }
            return Integer.MAX_VALUE / 2;
        }

        /** after 줄보다 아래를 by 줄만큼 내린다. 수식이 있는 줄을 내렸으면 true. */
        private boolean shift(int after, int by) {
            boolean formula = false;
            List<Integer> keys = new ArrayList<>(rows.tailMap(after, false).keySet());
            List<Element> elems = new ArrayList<>();
            keys.forEach(k -> elems.add(rows.remove(k)));
            for (int i = 0; i < keys.size(); i++) {
                int to = keys.get(i) + by;
                Element moved = elems.get(i);
                moved.setAttribute("r", String.valueOf(to));
                for (Element c : kids(moved, "c")) {
                    Matcher m = REF.matcher(c.getAttribute("r"));
                    if (m.matches()) {
                        c.setAttribute("r", m.group(1) + to);
                    }
                    formula |= !kids(c, "f").isEmpty();
                }
                rows.put(to, moved);
            }
            Node mc = xml.getElementsByTagNameNS(NS, "mergeCells").item(0);
            if (mc != null) {
                for (Element m : kids((Element) mc, "mergeCell")) {
                    String[] ab = m.getAttribute("ref").split(":");
                    Matcher a = REF.matcher(ab[0]);
                    Matcher b = REF.matcher(ab.length > 1 ? ab[1] : ab[0]);
                    if (a.matches() && b.matches() && Integer.parseInt(a.group(2)) > after) {
                        m.setAttribute("ref", a.group(1) + (Integer.parseInt(a.group(2)) + by) + ":" + b.group(1) + (Integer.parseInt(b.group(2)) + by));
                    }
                }
            }
            return formula;
        }

        /** 이 칸이 가로로 병합되어 있으면 병합의 마지막 열, 아니면 자기 열. */
        private int mergeEnd(int rn, int col) {
            Node mc = xml.getElementsByTagNameNS(NS, "mergeCells").item(0);
            if (mc == null) {
                return col;
            }
            for (Element m : kids((Element) mc, "mergeCell")) {
                String[] ab = m.getAttribute("ref").split(":");
                Matcher a = REF.matcher(ab[0]);
                Matcher b = REF.matcher(ab.length > 1 ? ab[1] : ab[0]);
                if (a.matches() && b.matches() && Integer.parseInt(a.group(2)) <= rn && rn <= Integer.parseInt(b.group(2))
                        && col(ab[0]) == col) {
                    return col(ab[1 < ab.length ? 1 : 0]);
                }
            }
            return col;
        }

        private TreeMap<Integer, String> texts(int rn) {
            TreeMap<Integer, String> out = new TreeMap<>();
            Element r = rows.get(rn);
            if (r != null) {
                for (Element c : kids(r, "c")) {
                    out.put(col(c.getAttribute("r")), text(c).strip());
                }
            }
            return out;
        }

        private String text(Element c) {
            String t = c.getAttribute("t");
            if ("inlineStr".equals(t)) {
                StringBuilder b = new StringBuilder();
                org.w3c.dom.NodeList ts = c.getElementsByTagNameNS(NS, "t");
                for (int i = 0; i < ts.getLength(); i++) {
                    b.append(ts.item(i).getTextContent());
                }
                return b.toString();
            }
            List<Element> v = kids(c, "v");
            if (v.isEmpty()) {
                return "";
            }
            String raw = v.get(0).getTextContent();
            if ("s".equals(t)) {
                try {
                    return shared.get(Integer.parseInt(raw.strip()));
                } catch (RuntimeException e) {
                    return "";
                }
            }
            return raw;
        }

        private Element row(int rn) {
            Element r = rows.get(rn);
            if (r != null) {
                return r;
            }
            r = xml.createElementNS(NS, data.getPrefix() == null ? "row" : data.getPrefix() + ":row");
            r.setAttribute("r", String.valueOf(rn));
            Integer after = rows.higherKey(rn);
            data.insertBefore(r, after == null ? null : rows.get(after));
            rows.put(rn, r);
            return r;
        }

        private Element cell(Element row, int rn, int col) {
            Element before = null;
            for (Element c : kids(row, "c")) {
                int cc = col(c.getAttribute("r"));
                if (cc == col) {
                    return c;
                }
                if (cc > col) {
                    before = c;
                    break;
                }
            }
            Element c = xml.createElementNS(NS, data.getPrefix() == null ? "c" : data.getPrefix() + ":c");
            c.setAttribute("r", letters(col) + rn);
            row.insertBefore(c, before);
            return c;
        }

        /** 칸에 글자를 넣는다 — 공유 문자열 표를 건드리지 않게 칸 안에 직접 적는다. 서식(s)은 그대로. */
        private void set(Element c, String value) {
            while (c.getFirstChild() != null) {
                c.removeChild(c.getFirstChild());
            }
            String prefix = data.getPrefix() == null ? "" : data.getPrefix() + ":";
            c.setAttribute("t", "inlineStr");
            Element is = xml.createElementNS(NS, prefix + "is");
            Element t = xml.createElementNS(NS, prefix + "t");
            t.setAttributeNS("http://www.w3.org/XML/1998/namespace", "xml:space", "preserve");
            t.setTextContent(TemplateFiller.clean(value == null ? "" : value));
            is.appendChild(t);
            c.appendChild(is);
        }
    }

    // ---------------------------------------------------------------- 도우미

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

    static int col(String ref) {
        int n = 0;
        for (int i = 0; i < ref.length() && Character.isLetter(ref.charAt(i)); i++) {
            n = n * 26 + (Character.toUpperCase(ref.charAt(i)) - 'A' + 1);
        }
        return n;
    }

    static String letters(int col) {
        StringBuilder b = new StringBuilder();
        for (int n = col; n > 0; n = (n - 1) / 26) {
            b.insert(0, (char) ('A' + (n - 1) % 26));
        }
        return b.toString();
    }

    private static List<Element> kids(Element parent, String local) {
        List<Element> out = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && local.equals(e.getLocalName())) {
                out.add(e);
            }
        }
        return out;
    }

    private static Document parse(byte[] raw) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(raw));
    }

    private static List<String> sharedStrings(byte[] raw) throws Exception {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        Document xml = parse(raw);
        for (Element si : kids(xml.getDocumentElement(), "si")) {
            StringBuilder b = new StringBuilder();
            org.w3c.dom.NodeList ts = si.getElementsByTagNameNS(NS, "t");
            for (int i = 0; i < ts.getLength(); i++) {
                // 윗주(rPh) 안의 글자는 화면에 보이는 글자가 아니다
                if (!"rPh".equals(ts.item(i).getParentNode().getLocalName())) {
                    b.append(ts.item(i).getTextContent());
                }
            }
            out.add(b.toString());
        }
        return out;
    }

    /** 시트 이름 → 파일 (통합 문서에 적힌 순서대로). */
    private static Map<String, String> sheets(Map<String, byte[]> parts) throws Exception {
        Map<String, String> target = new LinkedHashMap<>();
        byte[] rels = parts.get("xl/_rels/workbook.xml.rels");
        if (rels != null) {
            org.w3c.dom.NodeList rs = parse(rels).getElementsByTagNameNS("*", "Relationship");
            for (int i = 0; i < rs.getLength(); i++) {
                Element r = (Element) rs.item(i);
                String t = r.getAttribute("Target");
                target.put(r.getAttribute("Id"), t.startsWith("/") ? t.substring(1) : "xl/" + t);
            }
        }
        Map<String, String> out = new LinkedHashMap<>();
        org.w3c.dom.NodeList ss = parse(parts.get("xl/workbook.xml")).getElementsByTagNameNS(NS, "sheet");
        for (int i = 0; i < ss.getLength(); i++) {
            Element s = (Element) ss.item(i);
            String file = target.get(s.getAttributeNS(REL, "id"));
            if (file != null && file.contains("worksheets/")) {
                out.put(s.getAttribute("name"), file);
            }
        }
        return out;
    }

    /** 계산 순서 표는 칸 위치를 적어 둔 것이라 줄을 밀면 어긋난다 — 지우면 엑셀이 열 때 다시 만든다. */
    private static void dropCalcChain(Map<String, byte[]> parts) {
        if (parts.remove("xl/calcChain.xml") == null) {
            return;
        }
        for (String p : List.of("[Content_Types].xml", "xl/_rels/workbook.xml.rels")) {
            byte[] raw = parts.get(p);
            if (raw != null) {
                String s = new String(raw, StandardCharsets.UTF_8);
                s = s.replaceAll("<Override[^>]*calcChain[^>]*/>", "").replaceAll("<Relationship[^>]*calcChain[^>]*/>", "");
                parts.put(p, s.getBytes(StandardCharsets.UTF_8));
            }
        }
    }
}
