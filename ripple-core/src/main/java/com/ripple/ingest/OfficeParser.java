package com.ripple.ingest;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 워드(docx)·엑셀(xlsx)·파워포인트(pptx)·한글(hwpx) — 모두 zip 안의 XML. 외부 라이브러리 없이 읽는다.
 */
final class OfficeParser {
    private OfficeParser() {
    }

    // ================================================================== 공통 XML 도우미

    static String local(Node n) {
        String l = n.getLocalName();
        return l != null ? l : n.getNodeName().replaceFirst("^.*:", "");
    }

    static List<Element> kids(Node n) {
        List<Element> o = new ArrayList<>();
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c instanceof Element e) {
                o.add(e);
            }
        }
        return o;
    }

    static Element kid(Node n, String name) {
        for (Element e : kids(n)) {
            if (local(e).equals(name)) {
                return e;
            }
        }
        return null;
    }

    static List<Element> all(Node n, String name) {
        List<Element> o = new ArrayList<>();
        collect(n, name, o);
        return o;
    }

    private static void collect(Node n, String name, List<Element> o) {
        for (Element e : kids(n)) {
            if (local(e).equals(name)) {
                o.add(e);
            }
            collect(e, name, o);
        }
    }

    /** 접두어와 상관없이 속성 값 (w:val, r:id 등). */
    static String attr(Element e, String name) {
        if (e == null) {
            return null;
        }
        if (e.hasAttribute(name)) {
            return e.getAttribute(name);
        }
        var as = e.getAttributes();
        for (int i = 0; i < as.getLength(); i++) {
            Node a = as.item(i);
            if (local(a).equals(name)) {
                return a.getNodeValue();
            }
        }
        return null;
    }

    /** 관계 ID (r:id) — 같은 이름의 일반 id 속성과 헷갈리지 않게 이름공간으로 고른다. */
    static String relId(Element e) {
        var as = e.getAttributes();
        for (int i = 0; i < as.getLength(); i++) {
            Node a = as.item(i);
            String ns = a.getNamespaceURI();
            if ("id".equals(local(a)) && ns != null && ns.contains("relationships")) {
                return a.getNodeValue();
            }
        }
        return attr(e, "id");
    }

    /** .rels — Id → 대상 경로(기준 폴더 반영). */
    static Map<String, String> rels(SafeZip z, String relsPath, String baseDir) {
        Map<String, String> m = new HashMap<>();
        Document d = z.xml(relsPath);
        if (d == null) {
            return m;
        }
        for (Element r : all(d, "Relationship")) {
            String t = r.getAttribute("Target");
            if ("External".equals(r.getAttribute("TargetMode"))) {
                continue;
            }
            m.put(r.getAttribute("Id"), resolve(baseDir, t));
        }
        return m;
    }

    static String resolve(String baseDir, String target) {
        if (target.startsWith("/")) {
            return target.substring(1);
        }
        List<String> parts = new ArrayList<>(List.of((baseDir + "/" + target).split("/")));
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            if (p.isEmpty() || p.equals(".")) {
                continue;
            }
            if (p.equals("..")) {
                if (!out.isEmpty()) {
                    out.remove(out.size() - 1);
                }
            } else {
                out.add(p);
            }
        }
        return String.join("/", out);
    }

    static String coreTitle(SafeZip z) {
        Document d = z.xml("docProps/core.xml");
        if (d == null) {
            return null;
        }
        List<Element> t = all(d, "title");
        String s = t.isEmpty() ? null : t.get(0).getTextContent().strip();
        return s == null || s.isEmpty() ? null : s;
    }

    // ================================================================== 워드 (docx)

    static Extracted docx(byte[] data) throws IOException {
        SafeZip z = new SafeZip(data);
        Extracted out = new Extracted("docx");
        Document doc = z.xml("word/document.xml");
        if (doc == null) {
            throw new IOException("word/document.xml 이 없습니다");
        }
        Map<String, Integer> headingLevel = new HashMap<>();   // 스타일 ID → 제목 수준
        Map<String, Boolean> listStyle = new HashMap<>();
        Document styles = z.xml("word/styles.xml");
        if (styles != null) {
            for (Element s : all(styles, "style")) {
                String id = attr(s, "styleId");
                Element nm = kid(s, "name");
                String name = nm == null ? "" : String.valueOf(attr(nm, "val")).toLowerCase();
                Integer lv = null;
                Matcher m = Pattern.compile("^(?:heading|제목)\\s*(\\d)$").matcher(name);
                if (m.find()) {
                    lv = Integer.parseInt(m.group(1));
                } else if (name.equals("title") || name.equals("제목")) {
                    lv = 0;
                }
                Element ppr = kid(s, "pPr");
                Element ol = ppr == null ? null : kid(ppr, "outlineLvl");
                if (lv == null && ol != null) {
                    lv = Integer.parseInt(attr(ol, "val")) + 1;
                }
                if (lv != null && id != null) {
                    headingLevel.put(id, lv);
                }
                if (ppr != null && kid(ppr, "numPr") != null && id != null) {
                    listStyle.put(id, true);
                }
            }
        }
        out.title = coreTitle(z);
        Element body = kid(doc.getDocumentElement(), "body");
        String[] section = {null};
        if (body != null) {
            docxBlock(body, out, headingLevel, listStyle, section);
        }
        if (out.title == null) {
            out.lines.stream().filter(l -> l.kind() == Extracted.Kind.HEADING).findFirst().ifPresent(l -> out.title = l.text());
        }
        return out;
    }

    private static void docxBlock(Element parent, Extracted out, Map<String, Integer> hl, Map<String, Boolean> ls, String[] section) {
        for (Element e : kids(parent)) {
            switch (local(e)) {
                case "p" -> docxPara(e, out, hl, ls, section);
                case "tbl" -> TableText.emit(docxTable(e), loc(section[0]), out);
                case "sdt", "customXml", "smartTag" -> {
                    Element c = kid(e, "sdtContent");
                    docxBlock(c != null ? c : e, out, hl, ls, section);
                }
                default -> {
                }
            }
        }
    }

    private static String loc(String section) {
        return section == null ? "" : "'" + (section.length() > 40 ? section.substring(0, 40) + "…" : section) + "'";
    }

    private static void docxPara(Element p, Extracted out, Map<String, Integer> hl, Map<String, Boolean> ls, String[] section) {
        String text = runText(p);
        if (text.isBlank()) {
            return;
        }
        Element ppr = kid(p, "pPr");
        String style = ppr == null || kid(ppr, "pStyle") == null ? null : attr(kid(ppr, "pStyle"), "val");
        Integer level = style == null ? null : hl.get(style);
        Element ol = ppr == null ? null : kid(ppr, "outlineLvl");
        if (level == null && ol != null) {
            level = Integer.parseInt(attr(ol, "val")) + 1;
        }
        if (level != null && text.length() <= 120) {
            out.heading(text, loc(text), Math.max(1, level));
            section[0] = text;
        } else if ((ppr != null && kid(ppr, "numPr") != null) || (style != null && ls.containsKey(style))) {
            out.add(text, loc(section[0]), Extracted.Kind.LIST);
        } else {
            out.add(text, loc(section[0]), Extracted.Kind.TEXT);
        }
    }

    /** 문단 글 — 삭제 표시(delText)·필드 코드(instrText)는 뺀다. */
    private static String runText(Element p) {
        StringBuilder sb = new StringBuilder();
        walkRuns(p, sb);
        return sb.toString().replace(' ', ' ').replaceAll("[ \\t]+", " ").strip();
    }

    private static void walkRuns(Element n, StringBuilder sb) {
        for (Element e : kids(n)) {
            switch (local(e)) {
                case "t" -> sb.append(e.getTextContent());
                case "tab", "ptab" -> sb.append(' ');
                case "br", "cr" -> sb.append(' ');
                case "noBreakHyphen" -> sb.append('-');
                case "sym" -> sb.append(' ');
                case "del", "delText", "instrText", "rPr", "pPr", "fldData", "footnoteReference", "endnoteReference" -> {
                }
                case "tbl" -> {
                }
                default -> walkRuns(e, sb);
            }
        }
    }

    private static List<List<String>> docxTable(Element tbl) {
        List<List<String>> rows = new ArrayList<>();
        for (Element tr : kids(tbl)) {
            if (!local(tr).equals("tr")) {
                continue;
            }
            List<String> row = new ArrayList<>();
            int col = 0;
            for (Element tc : kids(tr)) {
                if (!local(tc).equals("tc")) {
                    continue;
                }
                Element pr = kid(tc, "tcPr");
                int span = 1;
                boolean vCont = false;
                if (pr != null) {
                    Element gs = kid(pr, "gridSpan");
                    if (gs != null) {
                        span = Math.max(1, Integer.parseInt(attr(gs, "val")));
                    }
                    Element vm = kid(pr, "vMerge");
                    vCont = vm != null && !"restart".equals(attr(vm, "val"));
                }
                StringBuilder sb = new StringBuilder();
                for (Element p : all(tc, "p")) {
                    String t = runText(p);
                    if (!t.isEmpty()) {
                        sb.append(sb.length() > 0 ? " " : "").append(t);
                    }
                }
                String v = sb.toString();
                if (vCont && v.isEmpty() && !rows.isEmpty()) {   // 세로 병합 — 윗칸 값을 이어 받음
                    List<String> up = rows.get(rows.size() - 1);
                    v = col < up.size() ? up.get(col) : "";
                }
                row.add(v);
                for (int i = 1; i < span; i++) {
                    row.add("");
                }
                col += span;
            }
            rows.add(row);
        }
        return rows;
    }

    // ================================================================== 엑셀 (xlsx)

    static Extracted xlsx(byte[] data) throws IOException {
        SafeZip z = new SafeZip(data);
        Extracted out = new Extracted("xlsx");
        Document wb = z.xml("xl/workbook.xml");
        if (wb == null) {
            throw new IOException("xl/workbook.xml 이 없습니다");
        }
        out.title = coreTitle(z);
        Map<String, String> rels = rels(z, "xl/_rels/workbook.xml.rels", "xl");
        boolean date1904 = all(wb, "workbookPr").stream().anyMatch(e -> "1".equals(attr(e, "date1904")) || "true".equals(attr(e, "date1904")));
        List<String> shared = new ArrayList<>();
        Document ss = z.xml("xl/sharedStrings.xml");
        if (ss != null) {
            for (Element si : all(ss, "si")) {
                StringBuilder sb = new StringBuilder();
                for (Element t : all(si, "t")) {
                    if (!"rPh".equals(local(t.getParentNode()))) {     // 일본어 후리가나 등 제외
                        sb.append(t.getTextContent());
                    }
                }
                shared.add(sb.toString());
            }
        }
        boolean[] dateStyle = dateStyles(z.xml("xl/styles.xml"));
        for (Element sh : all(wb, "sheet")) {
            String name = sh.getAttribute("name");
            String state = sh.getAttribute("state");
            if ("hidden".equals(state) || "veryHidden".equals(state)) {
                out.warn("숨김 시트 '" + name + "' 는 넣지 않았습니다");
                continue;
            }
            String path = rels.get(relId(sh));
            if (path == null || !z.has(path)) {
                continue;
            }
            out.pages++;
            sheet(z.xml(path), name, shared, dateStyle, date1904, out);
        }
        return out;
    }

    private static void sheet(Document d, String name, List<String> shared, boolean[] dateStyle, boolean d1904, Extracted out) {
        TreeMap<Integer, TreeMap<Integer, String>> grid = new TreeMap<>();
        java.util.Set<Integer> hiddenRows = new java.util.HashSet<>();
        int formulasNoValue = 0;
        for (Element row : all(d, "row")) {
            int r = Integer.parseInt(row.getAttribute("r").isEmpty() ? String.valueOf(grid.size() + 1) : row.getAttribute("r"));
            if ("1".equals(row.getAttribute("hidden")) || "true".equals(row.getAttribute("hidden"))) {
                hiddenRows.add(r);
            }
            int nextCol = 0;
            for (Element c : kids(row)) {
                if (!local(c).equals("c")) {
                    continue;
                }
                int col = c.getAttribute("r").isEmpty() ? nextCol : colIndex(c.getAttribute("r"));
                nextCol = col + 1;
                String t = c.getAttribute("t");
                Element v = kid(c, "v");
                String raw = v == null || v.getTextContent().isEmpty() ? null : v.getTextContent();
                String value;
                switch (t) {
                    case "s" -> value = raw == null ? "" : safeGet(shared, raw);
                    case "inlineStr" -> {
                        StringBuilder sb = new StringBuilder();
                        all(c, "t").forEach(x -> sb.append(x.getTextContent()));
                        value = sb.toString();
                    }
                    case "b" -> value = "1".equals(raw) ? "예" : "아니오";
                    case "e" -> value = raw == null ? "" : raw;     // #N/A 등 오류값은 그대로
                    case "str" -> value = raw == null ? "" : raw;
                    default -> {
                        if (raw == null) {
                            value = "";
                            if (kid(c, "f") != null) {
                                formulasNoValue++;
                            }
                        } else {
                            int s = c.getAttribute("s").isEmpty() ? 0 : Integer.parseInt(c.getAttribute("s"));
                            value = s < dateStyle.length && dateStyle[s] ? excelDate(raw, d1904) : number(raw);
                        }
                    }
                }
                if (!value.isBlank()) {
                    grid.computeIfAbsent(r, k -> new TreeMap<>()).put(col, value);
                }
            }
        }
        // 병합 셀 — 세로로 합친 칸은 아래 행에도 값을 채운다 (가로 병합은 제목 반복이 되므로 두지 않음)
        for (Element mc : all(d, "mergeCell")) {
            String[] ref = mc.getAttribute("ref").split(":");
            if (ref.length != 2) {
                continue;
            }
            int c1 = colIndex(ref[0]), r1 = rowIndex(ref[0]), c2 = colIndex(ref[1]), r2 = rowIndex(ref[1]);
            String v = grid.containsKey(r1) ? grid.get(r1).get(c1) : null;
            if (v == null || r2 <= r1 || r2 - r1 > 500) {
                continue;
            }
            for (int r = r1 + 1; r <= r2; r++) {
                grid.computeIfAbsent(r, k -> new TreeMap<>()).putIfAbsent(c1, v);
            }
            if (c2 < c1) {
                continue;
            }
        }
        if (formulasNoValue > 0) {
            out.warn("시트 '" + name + "' 수식 " + formulasNoValue + "칸은 계산된 값이 저장돼 있지 않아 비었습니다 (엑셀에서 열어 저장하면 채워짐)");
        }
        if (!hiddenRows.isEmpty()) {
            out.warn("시트 '" + name + "' 숨김 행 " + hiddenRows.size() + "개는 넣지 않았습니다");
        }
        List<List<String>> rows = new ArrayList<>();
        List<Integer> nums = new ArrayList<>();
        for (var e : grid.entrySet()) {
            if (hiddenRows.contains(e.getKey())) {
                continue;
            }
            int max = e.getValue().lastKey();
            List<String> row = new ArrayList<>();
            for (int c = 0; c <= Math.min(max, 200); c++) {
                row.add(e.getValue().getOrDefault(c, ""));
            }
            rows.add(row);
            nums.add(e.getKey());
        }
        String loc = "시트 '" + name + "'";
        out.heading(name, loc, 2);
        TableText.emitSheet(rows, nums, loc, out);
    }

    private static String safeGet(List<String> shared, String raw) {
        try {
            int i = Integer.parseInt(raw.trim());
            return i >= 0 && i < shared.size() ? shared.get(i) : "";
        } catch (NumberFormatException e) {
            return raw;
        }
    }

    /** 셀 서식 번호 → 날짜 서식 여부. 내장 14~22·45~47 + 사용자 서식 중 y·m·d·h 가 있는 것. */
    private static boolean[] dateStyles(Document st) {
        if (st == null) {
            return new boolean[0];
        }
        Map<Integer, Boolean> custom = new HashMap<>();
        for (Element nf : all(st, "numFmt")) {
            String code = nf.getAttribute("formatCode").replaceAll("\"[^\"]*\"", "").replaceAll("\\[[^]]*]", "").toLowerCase();
            custom.put(Integer.parseInt(nf.getAttribute("numFmtId")), code.matches(".*[ydh].*|.*m.*[ds].*|.*[ds].*m.*|.*yy.*"));
        }
        Element xfs = all(st, "cellXfs").stream().findFirst().orElse(null);
        if (xfs == null) {
            return new boolean[0];
        }
        List<Element> xs = all(xfs, "xf");
        boolean[] o = new boolean[xs.size()];
        for (int i = 0; i < xs.size(); i++) {
            String a = xs.get(i).getAttribute("numFmtId");
            int id = a.isEmpty() ? 0 : Integer.parseInt(a);
            o[i] = (id >= 14 && id <= 22) || (id >= 45 && id <= 47) || (id >= 27 && id <= 36) || (id >= 50 && id <= 58)
                    || Boolean.TRUE.equals(custom.get(id));
        }
        return o;
    }

    static String excelDate(String raw, boolean d1904) {
        try {
            double v = Double.parseDouble(raw);
            LocalDate base = d1904 ? LocalDate.of(1904, 1, 1) : LocalDate.of(1899, 12, 30);
            long days = (long) Math.floor(v);
            double frac = v - days;
            if (frac < 1e-9) {
                return base.plusDays(days).toString();
            }
            LocalDateTime t = base.plusDays(days).atStartOfDay().plusSeconds(Math.round(frac * 86400));
            return days == 0 ? t.toLocalTime().toString() : t.toString().replace('T', ' ');
        } catch (NumberFormatException e) {
            return raw;
        }
    }

    /** 2.8000000000000003 → 2.8, 1.0 → 1 */
    static String number(String raw) {
        try {
            BigDecimal b = new BigDecimal(raw.trim()).round(new MathContext(12)).stripTrailingZeros();
            return b.scale() < 0 && b.precision() - b.scale() <= 15 ? b.toBigInteger().toString() : b.toPlainString();
        } catch (NumberFormatException e) {
            return raw;
        }
    }

    static int colIndex(String ref) {
        int c = 0;
        for (char ch : ref.toCharArray()) {
            if (Character.isLetter(ch)) {
                c = c * 26 + (Character.toUpperCase(ch) - 'A' + 1);
            } else {
                break;
            }
        }
        return c - 1;
    }

    static int rowIndex(String ref) {
        String d = ref.replaceAll("[^0-9]", "");
        return d.isEmpty() ? 0 : Integer.parseInt(d);
    }

    // ================================================================== 파워포인트 (pptx)

    static Extracted pptx(byte[] data) throws IOException {
        SafeZip z = new SafeZip(data);
        Extracted out = new Extracted("pptx");
        Document pres = z.xml("ppt/presentation.xml");
        if (pres == null) {
            throw new IOException("ppt/presentation.xml 이 없습니다");
        }
        out.title = coreTitle(z);
        Map<String, String> rels = rels(z, "ppt/_rels/presentation.xml.rels", "ppt");
        int n = 0;
        for (Element sid : all(pres, "sldId")) {
            String path = rels.get(relId(sid));
            if (path == null || !z.has(path)) {
                continue;
            }
            n++;
            String loc = "슬라이드 " + n;
            Document s = z.xml(path);
            for (Element sp : all(s, "sp")) {
                boolean title = all(sp, "ph").stream().anyMatch(ph -> {
                    String t = ph.getAttribute("type");
                    return t.equals("title") || t.equals("ctrTitle");
                });
                for (Element p : all(sp, "p")) {
                    String t = drawText(p);
                    if (title) {
                        out.heading(t, loc, 2);
                        if (out.title == null && n == 1) {
                            out.title = t;
                        }
                    } else {
                        Element ppr = kid(p, "pPr");
                        boolean bullet = ppr != null && (kid(ppr, "buChar") != null || kid(ppr, "buAutoNum") != null
                                || !ppr.getAttribute("lvl").isEmpty());
                        out.add(t, loc, bullet ? Extracted.Kind.LIST : Extracted.Kind.TEXT);
                    }
                }
            }
            for (Element tbl : all(s, "tbl")) {
                List<List<String>> rows = new ArrayList<>();
                for (Element tr : all(tbl, "tr")) {
                    List<String> row = new ArrayList<>();
                    for (Element tc : all(tr, "tc")) {
                        StringBuilder sb = new StringBuilder();
                        for (Element p : all(tc, "p")) {
                            String t = drawText(p);
                            if (!t.isEmpty()) {
                                sb.append(sb.length() > 0 ? " " : "").append(t);
                            }
                        }
                        row.add(sb.toString());
                    }
                    rows.add(row);
                }
                TableText.emit(rows, loc, out);
            }
            // 발표자 메모
            String dir = path.substring(0, path.lastIndexOf('/'));
            Map<String, String> srels = rels(z, dir + "/_rels/" + path.substring(path.lastIndexOf('/') + 1) + ".rels", dir);
            for (String target : srels.values()) {
                if (target.contains("notesSlide") && z.has(target)) {
                    for (Element sp : all(z.xml(target), "sp")) {
                        boolean body = all(sp, "ph").stream().anyMatch(ph -> ph.getAttribute("type").equals("body"));
                        if (body) {
                            for (Element p : all(sp, "p")) {
                                out.add(drawText(p).isBlank() ? "" : "(발표자 메모) " + drawText(p), loc, Extracted.Kind.TEXT);
                            }
                        }
                    }
                }
            }
        }
        out.pages = n;
        return out;
    }

    private static String drawText(Element p) {
        StringBuilder sb = new StringBuilder();
        for (Element e : kids(p)) {
            switch (local(e)) {
                case "r", "fld" -> {
                    Element t = kid(e, "t");
                    if (t != null) {
                        sb.append(t.getTextContent());
                    }
                }
                case "br" -> sb.append(' ');
                default -> {
                }
            }
        }
        return sb.toString().replace(' ', ' ').replaceAll("\\s+", " ").strip();
    }

    // ================================================================== 한글 (hwpx)

    static Extracted hwpx(byte[] data) throws IOException {
        SafeZip z = new SafeZip(data);
        Extracted out = new Extracted("hwpx");
        List<String> sections = new ArrayList<>();
        Document hpf = z.xml("Contents/content.hpf");
        if (hpf != null) {
            Map<String, String> items = new HashMap<>();
            for (Element it : all(hpf, "item")) {
                items.put(it.getAttribute("id"), resolve("Contents", it.getAttribute("href").replaceFirst("^Contents/", "")));
            }
            for (Element ref : all(hpf, "itemref")) {
                String p = items.get(ref.getAttribute("idref"));
                if (p != null && p.matches(".*section\\d+\\.xml") && z.has(p)) {
                    sections.add(p);
                }
            }
            for (Element t : all(hpf, "title")) {
                if (!t.getTextContent().isBlank()) {
                    out.title = t.getTextContent().strip();
                }
            }
        }
        if (sections.isEmpty()) {
            for (String n : z.names()) {
                if (n.matches("Contents/section\\d+\\.xml")) {
                    sections.add(n);
                }
            }
            sections.sort((a, b) -> Integer.compare(Integer.parseInt(a.replaceAll("\\D", "")), Integer.parseInt(b.replaceAll("\\D", ""))));
        }
        if (sections.isEmpty()) {
            if (z.has("Preview/PrvText.txt")) {   // 미리보기 글만 있는 경우
                out.warn("본문 대신 미리보기 글(첫 부분)만 읽었습니다");
                for (String l : new String(z.bytes("Preview/PrvText.txt"), java.nio.charset.StandardCharsets.UTF_16LE).split("\\R")) {
                    out.add(l.replaceAll("[<>]", " "), "", Extracted.Kind.TEXT);
                }
                return out;
            }
            throw new IOException("한글 문서 본문(Contents/section*.xml)을 찾지 못했습니다");
        }
        String[] heading = {null};
        for (String sec : sections) {
            hwpBlock(z.xml(sec).getDocumentElement(), out, heading);
        }
        if (out.title == null && !out.lines.isEmpty()) {
            out.title = out.lines.get(0).text();
        }
        return out;
    }

    private static void hwpBlock(Element parent, Extracted out, String[] heading) {
        for (Element e : kids(parent)) {
            String n = local(e);
            if (n.equals("p")) {
                // 문단 안의 표는 따로 — 문단 글자에서는 뺀다
                StringBuilder sb = new StringBuilder();
                hwpText(e, sb);
                String t = sb.toString().replace(' ', ' ').replaceAll("\\s+", " ").strip();
                if (!t.isEmpty()) {
                    if (t.length() <= 60 && t.matches("^(제\\s*\\d+\\s*[장절조]|\\d+\\.|[IVX]+\\.|[가-하]\\.)\\s.*")) {
                        out.heading(t, loc(t), 2);
                        heading[0] = t;
                    } else {
                        out.add(t, loc(heading[0]), t.matches("^[-·•○□■◦※]\\s?.*") ? Extracted.Kind.LIST : Extracted.Kind.TEXT);
                    }
                }
                for (Element tbl : all(e, "tbl")) {
                    if (nearestTable(tbl) == null) {
                        TableText.emit(hwpTable(tbl), loc(heading[0]), out);
                    }
                }
            } else if (!n.equals("tbl")) {
                hwpBlock(e, out, heading);
            } else {
                TableText.emit(hwpTable(e), loc(heading[0]), out);
            }
        }
    }

    /** 표 바깥의 글만 (표 칸 안 글은 표에서 처리). */
    private static void hwpText(Element n, StringBuilder sb) {
        for (Element e : kids(n)) {
            switch (local(e)) {
                case "t" -> sb.append(e.getTextContent());
                case "tab", "lineBreak" -> sb.append(' ');
                case "tbl", "pic", "equation", "secPr", "ctrl" -> {
                }
                default -> hwpText(e, sb);
            }
        }
    }

    /** 표 안에 든 표인가 — 바깥 문단 처리 때 겹쳐 읽지 않게. */
    private static Element nearestTable(Element tbl) {
        for (Node p = tbl.getParentNode(); p != null; p = p.getParentNode()) {
            if (p instanceof Element pe && local(pe).equals("tbl")) {
                return pe;
            }
        }
        return null;
    }

    private static List<List<String>> hwpTable(Element tbl) {
        List<List<String>> rows = new ArrayList<>();
        for (Element tr : kids(tbl)) {
            if (!local(tr).equals("tr")) {
                continue;
            }
            List<String> row = new ArrayList<>();
            for (Element tc : kids(tr)) {
                if (!local(tc).equals("tc")) {
                    continue;
                }
                StringBuilder sb = new StringBuilder();
                for (Element p : all(tc, "p")) {
                    StringBuilder one = new StringBuilder();
                    hwpText(p, one);
                    String t = one.toString().strip();
                    if (!t.isEmpty()) {
                        sb.append(sb.length() > 0 ? " " : "").append(t);
                    }
                }
                row.add(sb.toString());
                Element span = kid(tc, "cellSpan");
                int cs = span == null || attr(span, "colSpan") == null ? 1 : Integer.parseInt(attr(span, "colSpan"));
                for (int i = 1; i < cs; i++) {
                    row.add("");
                }
            }
            rows.add(row);
        }
        return rows;
    }
}
