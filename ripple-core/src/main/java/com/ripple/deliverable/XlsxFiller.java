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
 * 머리글이 두 줄(세로로 병합한 칸 + 묶음 제목 아래 작은 제목)인 표도 읽는다 — 열마다 맨 아래 제목을 열 이름으로 본다.
 *
 * 줄이 모자라면 아래 내용을 밀어 내리고 줄을 넣는다. 엑셀에서 줄을 끼워 넣을 때처럼 함께 맞춘다 —
 * 병합 칸, 수식(다른 시트에서 이 시트를 가리키는 것 포함), 조건부 서식·입력 제한의 범위, 이름 정의(인쇄 영역),
 * 차트의 자료 범위, 엑셀 '표'의 범위. 채운 표를 끝까지 가리키던 범위(합계 등)는 넣은 줄까지 넓힌다.
 * 수식 값은 다시 계산해야 하므로 저장된 값을 지우고 열 때 계산하게 한다. 피벗 표의 원본 범위는 고치지 않는다.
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
            List<Op> ops = new ArrayList<>();
            Map<String, String> files = sheets(parts);
            Map<String, Document> docs = new LinkedHashMap<>();
            for (Map.Entry<String, String> sh : files.entrySet()) {
                byte[] raw = parts.get(sh.getValue());
                if (raw == null) {
                    continue;
                }
                Document xml = parse(raw);
                docs.put(sh.getKey(), xml);
                new Sheet(xml, shared, sh.getKey()).fill(d, scalars, used, report, ops);
            }
            adjust(parts, files, docs, ops, !report.tables.isEmpty(), report);
            for (Map.Entry<String, Document> e : docs.entrySet()) {
                parts.put(files.get(e.getKey()), TemplateFiller.serialize(e.getValue()));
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

    // ---------------------------------------------------------------- 줄을 넣은 뒤 범위 맞추기

    /** 줄 넣기 한 번 — sheet 의 after 줄 아래에 by 줄을 넣었다. top 은 채운 표의 머리글 첫 줄. */
    public record Op(String sheet, int after, int by, int top) {
    }

    private static final String BORN = "ripple.born";

    private static final Pattern TOKEN = Pattern.compile("\"(?:[^\"]|\"\")*\""
            + "|(?<![\\p{L}\\p{N}_.\\]!'$])(?:(?:'((?:[^']|'')+)'|([\\p{L}\\p{N}_.]+))!)?"
            + "(\\$?[A-Z]{1,3}\\$?)(\\d{1,7})(?::(\\$?[A-Z]{1,3}\\$?)(\\d{1,7}))?(?![\\p{L}\\p{N}_(.!])");
    private static final Pattern ROWS_ONLY = Pattern.compile("((?:'(?:[^']|'')+'|[\\p{L}\\p{N}_.]+)!\\$?)(\\d+)(:\\$?)(\\d+)(?![\\p{L}\\p{N}_(.!:])");

    /** 범위의 줄 번호 둘을 넣은 줄에 맞춘다. 채운 표를 끝까지 가리키던 범위는 넣은 줄까지 넓힌다. */
    private static int[] moved(int r1, Integer r2, Op op) {
        int a = r1 > op.after() ? r1 + op.by() : r1;
        if (r2 == null) {
            return new int[] {a};
        }
        int b = r2 > op.after() ? r2 + op.by() : r2;
        if (r2 == op.after() && r1 >= op.top() && r1 <= op.after()) {
            b = r2 + op.by();
        }
        return new int[] {a, b};
    }

    /**
     * 수식 하나를 줄 넣기에 맞춘다. owner 는 수식이 적힌 시트(시트 이름 없이 쓴 칸은 이 시트의 칸) —
     * 이름 정의·차트처럼 시트 이름을 꼭 적는 곳은 null.
     */
    public static String adjustFormula(String f, String owner, List<Op> ops) {
        return adjustFormula(f, owner, ops, false);
    }

    /** growSingle: 한 칸만 적힌 것도 범위로 넓힌다 — 차트 자료·입력 제한처럼 '이 칸들'을 가리키는 곳 (엑셀은 한 칸 범위를 $A$6 으로 적는다). */
    static String adjustFormula(String f, String owner, List<Op> ops, boolean growSingle) {
        String cur = f;
        for (Op op : ops) {
            Matcher m = TOKEN.matcher(cur);
            StringBuilder b = new StringBuilder();
            while (m.find()) {
                String rep = m.group();
                if (m.group(4) != null) {
                    String sheet = m.group(1) != null ? m.group(1).replace("''", "'") : m.group(2) != null ? m.group(2) : owner;
                    if (op.sheet().equals(sheet)) {
                        int[] r = moved(Integer.parseInt(m.group(4)), m.group(6) == null ? null : Integer.parseInt(m.group(6)), op);
                        String prefix = rep.substring(0, m.start(3) - m.start());
                        rep = prefix + m.group(3) + r[0] + (m.group(6) == null ? "" : ":" + m.group(5) + r[1]);
                        int row = Integer.parseInt(m.group(4));
                        if (growSingle && m.group(6) == null && row == op.after() && row > op.top()) {
                            rep = prefix + m.group(3) + row + ":" + m.group(3) + (row + op.by());
                        }
                    }
                }
                m.appendReplacement(b, Matcher.quoteReplacement(rep));
            }
            m.appendTail(b);
            cur = b.toString();
            if (owner == null) {
                // 줄만 적은 범위 — 인쇄 제목 줄 '시트'!$1:$4
                Matcher rm = ROWS_ONLY.matcher(cur);
                b = new StringBuilder();
                while (rm.find()) {
                    String head = rm.group(1);
                    String sheet = head.substring(0, head.lastIndexOf('!'));
                    sheet = sheet.startsWith("'") ? sheet.substring(1, sheet.length() - 1).replace("''", "'") : sheet;
                    String rep = rm.group();
                    if (op.sheet().equals(sheet)) {
                        int[] r = moved(Integer.parseInt(rm.group(2)), Integer.parseInt(rm.group(4)), op);
                        rep = head + r[0] + rm.group(3) + r[1];
                    }
                    rm.appendReplacement(b, Matcher.quoteReplacement(rep));
                }
                rm.appendTail(b);
                cur = b.toString();
            }
        }
        return cur;
    }

    /** 칸·범위 목록("A5:G5 A9")을 줄 넣기에 맞춘다 — 조건부 서식·입력 제한·표 범위. */
    public static String adjustRefs(String refs, String sheet, List<Op> ops) {
        return adjustRefs(refs, sheet, ops, true);
    }

    static String adjustRefs(String refs, String sheet, List<Op> ops, boolean growSingle) {
        StringBuilder b = new StringBuilder();
        for (String one : refs.trim().split("\\s+")) {
            b.append(b.length() == 0 ? "" : " ").append(adjustFormula(one, sheet, ops, growSingle));
        }
        return b.toString();
    }

    /** 수식을 아래 줄로 이어 채운다 — 줄 번호에 $ 가 없는 칸만 delta 줄 내린다 (엑셀의 채우기 핸들과 같다). */
    public static String fillDown(String f, int delta) {
        Matcher m = TOKEN.matcher(f);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            String rep = m.group();
            if (m.group(4) != null) {
                String prefix = rep.substring(0, m.start(3) - m.start());
                boolean fixA = m.group(3).length() > 1 && m.group(3).endsWith("$");
                String a = m.group(3) + (fixA ? m.group(4) : String.valueOf(Integer.parseInt(m.group(4)) + delta));
                String z = m.group(6) == null ? "" : ":" + m.group(5) + (m.group(5).endsWith("$") ? m.group(6) : String.valueOf(Integer.parseInt(m.group(6)) + delta));
                rep = prefix + a + z;
            }
            m.appendReplacement(b, Matcher.quoteReplacement(rep));
        }
        m.appendTail(b);
        return b.toString();
    }

    private static void adjust(Map<String, byte[]> parts, Map<String, String> files, Map<String, Document> docs, List<Op> ops,
            boolean filled, TemplateFiller.Report report) throws Exception {
        int formulas = 0;
        int ranges = 0;
        boolean anyFormula = false;
        for (Map.Entry<String, Document> e : docs.entrySet()) {
            String sheet = e.getKey();
            List<Op> own = ops.stream().filter(o -> o.sheet().equals(sheet)).toList();
            for (String tag : List.of("f", "formula", "formula1", "formula2")) {
                org.w3c.dom.NodeList fs = e.getValue().getElementsByTagNameNS(NS, tag);
                for (int i = 0; i < fs.getLength(); i++) {
                    Element f = (Element) fs.item(i);
                    anyFormula |= tag.equals("f");
                    String before = f.getTextContent();
                    // 채우면서 새로 적은 수식은 그 뒤에 넣은 줄에만 맞춘다
                    Object born = f.getUserData(BORN);
                    String after = adjustFormula(before, sheet, born instanceof Integer k ? ops.subList(Math.min(k, ops.size()), ops.size()) : ops);
                    if (!after.equals(before)) {
                        f.setTextContent(after);
                        formulas++;
                    }
                    if (f.hasAttribute("ref") && !own.isEmpty()) {
                        f.setAttribute("ref", adjustRefs(f.getAttribute("ref"), sheet, own, false));
                    }
                    // 저장된 값은 채우기 전의 값이다 — 지우고 엑셀이 열 때 다시 계산하게 한다
                    if (filled && tag.equals("f")) {
                        Element c = (Element) f.getParentNode();
                        kids(c, "v").forEach(c::removeChild);
                        if ("str".equals(c.getAttribute("t")) || "b".equals(c.getAttribute("t")) || "e".equals(c.getAttribute("t"))) {
                            c.removeAttribute("t");
                        }
                    }
                }
            }
            if (own.isEmpty()) {
                continue;
            }
            for (String[] ta : new String[][] {{"conditionalFormatting", "sqref"}, {"dataValidation", "sqref"}, {"autoFilter", "ref"},
                    {"hyperlink", "ref"}, {"protectedRange", "sqref"}, {"ignoredError", "sqref"}}) {
                org.w3c.dom.NodeList ns = e.getValue().getElementsByTagNameNS(NS, ta[0]);
                for (int i = 0; i < ns.getLength(); i++) {
                    Element el = (Element) ns.item(i);
                    if (el.hasAttribute(ta[1])) {
                        String before = el.getAttribute(ta[1]);
                        String after = adjustRefs(before, sheet, own, ta[1].equals("sqref"));
                        if (!after.equals(before)) {
                            el.setAttribute(ta[1], after);
                            ranges++;
                        }
                    }
                }
            }
        }
        int names = 0;
        int charts = 0;
        int tables = 0;
        Document wb = parse(parts.get("xl/workbook.xml"));
        boolean wbChanged = false;
        if (!ops.isEmpty()) {
            org.w3c.dom.NodeList dn = wb.getElementsByTagNameNS(NS, "definedName");
            for (int i = 0; i < dn.getLength(); i++) {
                String before = dn.item(i).getTextContent();
                String after = adjustFormula(before, null, ops);
                if (!after.equals(before)) {
                    dn.item(i).setTextContent(after);
                    names++;
                    wbChanged = true;
                }
            }
            Pattern cf = Pattern.compile("(<c:f>)([^<]*)(</c:f>)");
            for (String p : new ArrayList<>(parts.keySet())) {
                if (p.startsWith("xl/charts/") && p.endsWith(".xml")) {
                    Matcher m = cf.matcher(new String(parts.get(p), StandardCharsets.UTF_8));
                    StringBuilder b = new StringBuilder();
                    int n = 0;
                    while (m.find()) {
                        String before = m.group(2).replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
                        String after = adjustFormula(before, null, ops, true);
                        n += after.equals(before) ? 0 : 1;
                        m.appendReplacement(b, Matcher.quoteReplacement(m.group(1) + after.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + m.group(3)));
                    }
                    m.appendTail(b);
                    if (n > 0) {
                        parts.put(p, b.toString().getBytes(StandardCharsets.UTF_8));
                        charts += n;
                    }
                }
            }
            // 엑셀 '표' — 시트에 딸린 표 정의의 범위
            Pattern ref = Pattern.compile("(<(?:table|autoFilter)\\b[^>]*?\\bref=\")([^\"]+)(\")");
            for (Map.Entry<String, String> sh : files.entrySet()) {
                List<Op> own = ops.stream().filter(o -> o.sheet().equals(sh.getKey())).toList();
                String file = sh.getValue();
                byte[] rels = parts.get(file.substring(0, file.lastIndexOf('/') + 1) + "_rels/" + file.substring(file.lastIndexOf('/') + 1) + ".rels");
                if (own.isEmpty() || rels == null) {
                    continue;
                }
                Matcher t = Pattern.compile("Target=\"(?:\\.\\./|/xl/)?(tables/[^\"]+)\"").matcher(new String(rels, StandardCharsets.UTF_8));
                while (t.find()) {
                    String p = "xl/" + t.group(1);
                    if (!parts.containsKey(p)) {
                        continue;
                    }
                    Matcher m = ref.matcher(new String(parts.get(p), StandardCharsets.UTF_8));
                    StringBuilder b = new StringBuilder();
                    boolean changed = false;
                    while (m.find()) {
                        String after = adjustRefs(m.group(2), sh.getKey(), own);
                        changed |= !after.equals(m.group(2));
                        m.appendReplacement(b, Matcher.quoteReplacement(m.group(1) + after + m.group(3)));
                    }
                    m.appendTail(b);
                    if (changed) {
                        parts.put(p, b.toString().getBytes(StandardCharsets.UTF_8));
                        tables++;
                    }
                }
            }
        }
        if (filled && (anyFormula || charts > 0)) {
            // 열 때 전체를 다시 계산
            Element root = wb.getDocumentElement();
            List<Element> calc = kids(root, "calcPr");
            Element pr;
            if (calc.isEmpty()) {
                pr = wb.createElementNS(NS, root.getPrefix() == null ? "calcPr" : root.getPrefix() + ":calcPr");
                Node afterNode = null;
                for (String tag : List.of("sheets", "functionGroups", "externalReferences", "definedNames")) {
                    List<Element> k = kids(root, tag);
                    if (!k.isEmpty()) {
                        afterNode = k.get(0);
                    }
                }
                root.insertBefore(pr, afterNode == null ? null : afterNode.getNextSibling());
            } else {
                pr = calc.get(0);
            }
            pr.setAttribute("fullCalcOnLoad", "1");
            wbChanged = true;
        }
        if (wbChanged) {
            parts.put("xl/workbook.xml", TemplateFiller.serialize(wb));
        }
        if (!ops.isEmpty()) {
            int rowsIn = ops.stream().mapToInt(Op::by).sum();
            List<String> what = new ArrayList<>();
            if (formulas > 0) {
                what.add("수식 " + formulas + "개");
            }
            if (ranges > 0) {
                what.add("조건부 서식·입력 제한 등 범위 " + ranges + "개");
            }
            if (names > 0) {
                what.add("이름 정의(인쇄 영역 등) " + names + "개");
            }
            if (charts > 0) {
                what.add("차트 자료 범위 " + charts + "개");
            }
            if (tables > 0) {
                what.add("엑셀 표 범위 " + tables + "개");
            }
            report.adjusted.add("줄 " + rowsIn + "개를 끼워 넣으면서 " + (what.isEmpty() ? "아래 내용과 병합 칸을 내렸습니다" : "아래 내용·병합 칸을 내리고 " + String.join(", ", what) + "를 맞췄습니다"));
        }
        if (filled && anyFormula) {
            report.adjusted.add("수식 값은 엑셀에서 열 때 다시 계산됩니다 (저장돼 있던 값은 채우기 전의 값이라 지웠습니다)");
        }
        if (filled && parts.keySet().stream().anyMatch(p -> p.startsWith("xl/pivotTables/"))) {
            report.unmappedColumns.add("피벗 표가 있습니다 — 피벗 표의 원본 범위는 고치지 않습니다. 엑셀에서 원본 범위를 확인하고 새로 고치세요");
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

        /** 채운다. 줄을 넣은 곳은 ops 에 적는다 (범위는 나중에 한꺼번에 맞춘다). */
        void fill(Doc d, Map<String, String> scalars, Set<String> used, TemplateFiller.Report report, List<Op> ops) {
            if (data == null) {
                return;
            }
            Doc.Section sec = matchSection(name, d);
            Set<Integer> tableRows = new java.util.HashSet<>();
            Integer rn = rows.isEmpty() ? null : rows.firstKey();
            while (rn != null) {
                // 머리글이 두 줄이면(세로로 병합한 칸이 있으면) 아래 줄까지 한 머리글로 본다
                int hEnd = headerEnd(rn);
                TreeMap<Integer, String> header = hEnd == rn ? texts(rn) : combinedHeader(rn, hEnd);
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
                // 리플 값이 들어갈 열에 수식이 적혀 있어도 채우지 않는다 — 수식을 지우지 않는다
                final Map<String, String> fm = bestMap;
                boolean formulaInTheWay = best != null && header.entrySet().stream()
                        .anyMatch(h -> fm.containsKey(h.getValue()) && formulaCols(hEnd + 1).contains(h.getKey()));
                if (best != null && !formulaInTheWay && blankBelow(hEnd, header.keySet())) {
                    String label = "시트 '" + name + "' " + rn + (hEnd > rn ? "~" + hEnd : "") + "행의 표 [" + String.join(", ", header.values()) + "]";
                    final int top = rn;
                    rn = hEnd;   // 아래부터는 머리글의 마지막 줄 기준
                    // 본으로 쓸 줄의 서식은 줄을 밀기 전에 읽어 둔다
                    Element model = rows.get(rn + 1);
                    Map<Integer, String> styles = new LinkedHashMap<>();
                    if (model != null) {
                        for (Element c : kids(model, "c")) {
                            styles.put(col(c.getAttribute("r")), c.getAttribute("s"));
                        }
                    }
                    // 본 줄에 수식이 있으면(계산 열) 새 줄에도 이어 채운다 — 리플 값이 들어가는 열은 빼고
                    Map<Integer, String> modelFormulas = new LinkedHashMap<>();
                    if (model != null) {
                        for (Element c : kids(model, "c")) {
                            List<Element> f = kids(c, "f");
                            String mapped = header.get(col(c.getAttribute("r")));
                            if (!f.isEmpty() && !f.get(0).hasAttribute("t") && !f.get(0).getTextContent().isBlank()
                                    && (mapped == null || !bestMap.containsKey(mapped))) {
                                modelFormulas.put(col(c.getAttribute("r")), f.get(0).getTextContent());
                            }
                        }
                    }
                    String height = model == null ? "" : model.getAttribute("ht");
                    int room = roomBelow(rn);
                    // 본 줄에서 가로로 병합한 칸 — 새 줄에도 같게 병합한다
                    List<int[]> modelMerges = new ArrayList<>();
                    if (room > 0) {
                        for (int[] m : merges()) {
                            if (m[0] == rn + 1 && m[2] == rn + 1 && m[3] > m[1]) {
                                modelMerges.add(m);
                            }
                        }
                    }
                    if (best.rows.size() > room) {
                        shift(rn + room, best.rows.size() - room);
                        ops.add(new Op(name, rn + room, best.rows.size() - room, top));
                    }
                    for (int i = 1; i < best.rows.size(); i++) {
                        for (int[] m : modelMerges) {
                            addMerge(rn + 1 + i, m[1], m[3]);
                        }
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
                        if (i > 0) {
                            for (Map.Entry<Integer, String> mf : modelFormulas.entrySet()) {
                                Element c = cell(row, rn + 1 + i, mf.getKey());
                                if (!kids(c, "f").isEmpty()) {
                                    continue;   // 양식에 이미 수식이 적힌 줄
                                }
                                while (c.getFirstChild() != null) {
                                    c.removeChild(c.getFirstChild());
                                }
                                c.removeAttribute("t");
                                Element f = xml.createElementNS(NS, data.getPrefix() == null ? "f" : data.getPrefix() + ":f");
                                f.setTextContent(fillDown(mf.getValue(), i));
                                f.setUserData(BORN, ops.size(), null);
                                c.appendChild(f);
                            }
                        }
                        tableRows.add(rn + 1 + i);
                    }
                    if (!modelFormulas.isEmpty() && best.rows.size() > 1) {
                        report.adjusted.add("양식 " + label + " 의 수식 열 " + modelFormulas.size() + "개를 아래 줄에도 이어 채웠습니다");
                    }
                    for (int h = top; h <= rn; h++) {
                        tableRows.add(h);
                    }
                    used.add(best.key);
                    report.tables.add("양식 " + label + " ← 리플 " + best.key + " (" + best.rows.size() + "행)");
                    for (Map.Entry<Integer, String> h : header.entrySet()) {
                        // 양식의 수식으로 채워지는 열은 못 채운 열이 아니다
                        if (!bestMap.containsKey(h.getValue()) && !modelFormulas.containsKey(h.getKey())) {
                            report.unmappedColumns.add("양식 " + label + " 의 열 '" + h.getValue() + "'");
                        }
                    }
                    rn = rows.higherKey(rn + Math.max(best.rows.size(), 0));
                    continue;
                }
                if (best == null && header.size() >= 3 && looksLikeHeader(hEnd, header)) {
                    report.untouched.add("양식 시트 '" + name + "' " + rn + (hEnd > rn ? "~" + hEnd : "") + "행의 표 [" + String.join(", ", header.values()) + "]");
                    for (int h = rn; h <= hEnd; h++) {
                        tableRows.add(h);
                    }
                    rn = rows.higherKey(hEnd);
                    continue;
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
        }

        /** 병합 칸 목록 — {첫 줄, 첫 열, 끝 줄, 끝 열}. */
        private List<int[]> merges() {
            List<int[]> out = new ArrayList<>();
            Node mc = xml.getElementsByTagNameNS(NS, "mergeCells").item(0);
            if (mc == null) {
                return out;
            }
            for (Element m : kids((Element) mc, "mergeCell")) {
                String[] ab = m.getAttribute("ref").split(":");
                Matcher a = REF.matcher(ab[0]);
                Matcher b = REF.matcher(ab.length > 1 ? ab[1] : ab[0]);
                if (a.matches() && b.matches()) {
                    out.add(new int[] {Integer.parseInt(a.group(2)), col(a.group(1)), Integer.parseInt(b.group(2)), col(b.group(1))});
                }
            }
            return out;
        }

        private void addMerge(int rn, int c1, int c2) {
            Element mc = (Element) xml.getElementsByTagNameNS(NS, "mergeCells").item(0);
            if (mc == null) {
                return;
            }
            Element m = xml.createElementNS(NS, mc.getPrefix() == null ? "mergeCell" : mc.getPrefix() + ":mergeCell");
            m.setAttribute("ref", letters(c1) + rn + ":" + letters(c2) + rn);
            mc.appendChild(m);
            mc.setAttribute("count", String.valueOf(kids(mc, "mergeCell").size()));
        }

        /** 이 줄에서 시작해 아래로 병합한 머리글 칸이 있으면 그 끝 줄 (머리글은 많아야 세 줄로 본다). 없으면 이 줄. */
        private int headerEnd(int rn) {
            int end = rn;
            TreeMap<Integer, String> t = texts(rn);
            for (int[] m : merges()) {
                if (m[0] == rn && m[2] > rn && m[2] <= rn + 2 && !TemplateFiller.placeholderLike(t.getOrDefault(m[1], ""))) {
                    end = Math.max(end, m[2]);
                }
            }
            return end;
        }

        /**
         * 여러 줄 머리글을 열마다 하나의 이름으로 — 그 열의 맨 아래 제목. 아래 제목이 겹치면(계획·실적 아래 '시작일'이 둘) 묶음 제목을 앞에 붙인다.
         */
        private TreeMap<Integer, String> combinedHeader(int rn, int hEnd) {
            TreeMap<Integer, String> leaf = new TreeMap<>();
            Map<Integer, String> group = new LinkedHashMap<>();
            TreeMap<Integer, String> first = texts(rn);
            List<int[]> ms = merges();
            for (int r = hEnd; r >= rn; r--) {
                for (Map.Entry<Integer, String> e : texts(r).entrySet()) {
                    if (TemplateFiller.placeholderLike(e.getValue()) || leaf.containsKey(e.getKey())) {
                        continue;
                    }
                    leaf.put(e.getKey(), e.getValue());
                    if (r > rn) {
                        // 이 열을 덮는 첫 줄의 가로 병합 칸이 묶음 제목
                        for (int[] m : ms) {
                            if (m[0] == rn && m[1] <= e.getKey() && e.getKey() <= m[3]) {
                                group.put(e.getKey(), first.getOrDefault(m[1], ""));
                            }
                        }
                        group.putIfAbsent(e.getKey(), first.getOrDefault(e.getKey(), ""));
                    }
                }
            }
            Map<String, Integer> seen = new LinkedHashMap<>();
            leaf.values().forEach(v -> seen.merge(v, 1, Integer::sum));
            for (Map.Entry<Integer, String> e : leaf.entrySet()) {
                String g = group.getOrDefault(e.getKey(), "");
                if (seen.get(e.getValue()) > 1 && !g.isBlank()) {
                    e.setValue(g + " " + e.getValue());
                }
            }
            return leaf;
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
            TreeMap<Integer, String> below = typed(rn + 1);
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
            // 본 줄(머리글 바로 아래)의 계산 열과 같은 열에만 수식이 있는 줄은 빈 줄로 본다. 다른 열에 수식이 있으면 합계 같은 줄이다
            Set<Integer> modelCols = formulaCols(rn + 1);
            while (next != null) {
                if (typed(next).values().stream().anyMatch(v -> !TemplateFiller.placeholderLike(v))
                        || !modelCols.containsAll(formulaCols(next))) {
                    return next - rn - 1;
                }
                next = rows.higherKey(next);
            }
            return Integer.MAX_VALUE / 2;
        }

        /** after 줄보다 아래를 by 줄만큼 내린다. 수식·범위는 나중에 한꺼번에 맞춘다 (adjust). */
        private void shift(int after, int by) {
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

        private Set<Integer> formulaCols(int rn) {
            Set<Integer> out = new java.util.TreeSet<>();
            Element r = rows.get(rn);
            if (r != null) {
                for (Element c : kids(r, "c")) {
                    if (!kids(c, "f").isEmpty()) {
                        out.add(col(c.getAttribute("r")));
                    }
                }
            }
            return out;
        }

        /** 사람이 적어 넣은 글자만 — 수식 칸은 뺀다 (본 줄의 계산 열은 '이미 적힌 값'이 아니다). */
        private TreeMap<Integer, String> typed(int rn) {
            TreeMap<Integer, String> out = new TreeMap<>();
            Element r = rows.get(rn);
            if (r != null) {
                for (Element c : kids(r, "c")) {
                    if (kids(c, "f").isEmpty()) {
                        out.put(col(c.getAttribute("r")), text(c).strip());
                    }
                }
            }
            return out;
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
