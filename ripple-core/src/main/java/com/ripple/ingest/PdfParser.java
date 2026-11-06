package com.ripple.ingest;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * PDF → 줄. 내용 스트림을 직접 해석해 글자마다 위치·크기를 얻고, 위치로 줄·단(2단)·표 칸을 다시 맞춘다.
 * (텍스트 추출 순서가 아니라 화면에 보이는 배치를 따른다 — 2단 문서·고정 머리말이 섞이지 않게)
 */
final class PdfParser {
    private PdfParser() {
    }

    /** 글자 하나 (페이지 좌표, 기준선). */
    static final class G {
        String t;
        double x, y, w, size;
        boolean artifact;
        int dir;      // 0·90·180·270 — 글 방향

        G(String t, double x, double y, double w, double size, boolean artifact, int dir) {
            this.t = t;
            this.x = x;
            this.y = y;
            this.w = w;
            this.size = size;
            this.artifact = artifact;
            this.dir = dir;
        }
    }

    static Extracted parse(byte[] data) {
        Extracted out = new Extracted("pdf");
        Pdf pdf = new Pdf(data);
        if (pdf.crypt != null && !pdf.crypt.ok) {
            return Extracted.refused("pdf", Extracted.Status.ENCRYPTED,
                    "열기 암호가 걸린 PDF 입니다 (" + pdf.crypt.method + "). 암호를 풀고 저장한 PDF 를 올려 주세요");
        }
        if (pdf.crypt != null) {
            out.warn("인쇄·복사 제한 암호(" + pdf.crypt.method + ")가 걸린 PDF — 열기 암호가 없어 읽었습니다");
        }
        pdf.notes.forEach(out::warn);
        if (pdf.truncated) {
            out.status = Extracted.Status.WARN;
        }
        Map<String, Object> info = pdf.info();
        if (info != null && pdf.resolve(info.get("Title")) instanceof Pdf.Str t) {
            String title = t.text().strip();
            if (!title.isEmpty() && !title.matches("(?i).*\\.(html?|docx?|hwp|pptx?|xlsx?)$") && !title.matches("(?i)untitled|제목 없음")) {
                out.title = title;
            }
        }
        List<Map<String, Object>> pages = pages(pdf);
        if (pages.isEmpty()) {
            return Extracted.refused("pdf", Extracted.Status.FAIL, "PDF 안에서 쪽(page)을 찾지 못했습니다 — 손상된 파일입니다");
        }
        Map<Object, PdfFont> fontCache = new IdentityHashMap<>();
        int n = 0, empty = 0;
        for (Map<String, Object> page : pages) {
            n++;
            Page pg = new Page(pdf, fontCache);
            List<Object> box = pdf.array(inherited(pdf, page, "MediaBox"));
            double pw = box.size() == 4 ? Math.abs(pdf.number(box.get(2), 612) - pdf.number(box.get(0), 0)) : 612;
            double ph = box.size() == 4 ? Math.abs(pdf.number(box.get(3), 792) - pdf.number(box.get(1), 0)) : 792;
            Map<String, Object> res = pdf.dict(inherited(pdf, page, "Resources"));
            try {
                byte[] content = contents(pdf, page.get("Contents"));
                pg.run(content, res, new double[] {1, 0, 0, 1, 0, 0}, 0);
            } catch (RuntimeException e) {
                out.warn(n + "쪽 일부를 읽지 못했습니다 (" + e.getClass().getSimpleName() + ")");
            }
            int before = out.lines.size();
            int chars = layout(pg.glyphs, "p." + n, out);
            out.unmapped += pg.unmapped;
            if (chars < 10 && pg.imageArea >= 0.25 * pw * ph) {
                out.imageOnlyPages++;
                out.lines.subList(before, out.lines.size()).clear();
            } else if (chars == 0) {
                empty++;
            }
            if (pg.rotatedDropped > 20) {
                out.warn(n + "쪽 기울어진 글(워터마크 등) " + pg.rotatedDropped + "자는 뺐습니다");
            }
        }
        out.pages = n;
        if (empty > 0 && empty < n) {
            out.warn("글이 없는 쪽 " + empty + "개 (빈 쪽이거나 그림만 있는 쪽)");
        }
        if (out.title == null) {
            out.lines.stream().filter(l -> l.kind() == Extracted.Kind.HEADING).findFirst().ifPresent(l -> out.title = l.text());
        }
        return out;
    }

    // ================================================================== 쪽 목록

    private static List<Map<String, Object>> pages(Pdf pdf) {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<String, Object> cat = pdf.catalog();
        if (cat != null) {
            walk(pdf, pdf.dict(cat.get("Pages")), out, new HashSet<>(), null, 0);
        }
        if (out.isEmpty()) {   // 쪽 트리가 깨졌으면 /Type /Page 객체를 번호 순으로
            pdf.objects.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
                Map<String, Object> d = e.getValue() instanceof Map ? pdf.dict(e.getValue()) : null;
                if (d != null && "Page".equals(Pdf.name(d.get("Type")))) {
                    out.add(d);
                }
            });
        }
        return out;
    }

    private static void walk(Pdf pdf, Map<String, Object> node, List<Map<String, Object>> out, Set<Object> seen,
                             Map<String, Object> parent, int depth) {
        if (node == null || depth > 64 || !seen.add(node)) {
            return;
        }
        if (parent != null && !node.containsKey("__parent")) {
            node.put("__parent", parent);
        }
        String type = Pdf.name(node.get("Type"));
        List<Object> kids = pdf.array(node.get("Kids"));
        if ("Page".equals(type) || (type == null && kids.isEmpty() && node.containsKey("Contents"))) {
            out.add(node);
            return;
        }
        for (Object k : kids) {
            walk(pdf, pdf.dict(k), out, seen, node, depth + 1);
        }
    }

    /** 부모 쪽 트리에서 물려받는 값 (Resources·MediaBox). */
    @SuppressWarnings("unchecked")
    private static Object inherited(Pdf pdf, Map<String, Object> page, String key) {
        Map<String, Object> n = page;
        for (int i = 0; i < 64 && n != null; i++) {
            if (n.get(key) != null) {
                return n.get(key);
            }
            Object p = n.get("__parent");
            n = p instanceof Map ? (Map<String, Object>) p : pdf.dict(n.get("Parent"));
        }
        return null;
    }

    private static byte[] contents(Pdf pdf, Object c) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (Object o : pdf.array(c)) {
            Object s = pdf.resolve(o);
            if (s instanceof Pdf.Stream st) {
                try {
                    byte[] d = pdf.decode(st);
                    out.write(d, 0, d.length);
                    out.write('\n');
                } catch (RuntimeException ignored) {
                    // 못 푸는 조각은 건너뜀
                }
            }
        }
        return out.toByteArray();
    }

    // ================================================================== 내용 스트림 해석

    static final class Page {
        final Pdf pdf;
        final Map<Object, PdfFont> fonts;
        final List<G> glyphs = new ArrayList<>();
        double imageArea;
        int unmapped, rotatedDropped;
        private final Set<Object> formStack = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

        Page(Pdf pdf, Map<Object, PdfFont> fonts) {
            this.pdf = pdf;
            this.fonts = fonts;
        }

        static final class State {
            double[] ctm;
            double tc, tw, th = 1, tl, rise, fs = 1;
            PdfFont font;

            State copy() {
                State s = new State();
                s.ctm = ctm.clone();
                s.tc = tc;
                s.tw = tw;
                s.th = th;
                s.tl = tl;
                s.rise = rise;
                s.fs = fs;
                s.font = font;
                return s;
            }
        }

        void run(byte[] content, Map<String, Object> res, double[] ctm, int depth) {
            if (depth > 8) {
                return;
            }
            Map<String, Object> fontRes = res == null ? null : pdf.dict(res.get("Font"));
            Map<String, Object> xobj = res == null ? null : pdf.dict(res.get("XObject"));
            Deque<State> stack = new ArrayDeque<>();
            Deque<Boolean> marked = new ArrayDeque<>();
            State st = new State();
            st.ctm = ctm;
            double[] tm = {1, 0, 0, 1, 0, 0}, tlm = {1, 0, 0, 1, 0, 0};
            List<Object> ops = new ArrayList<>();
            Pdf.Lexer lx = new Pdf.Lexer(content, 0);
            while (true) {
                Object v;
                try {
                    if (lx.eof()) {
                        break;
                    }
                    v = lx.next();
                } catch (RuntimeException e) {
                    break;
                }
                if (!(v instanceof Pdf.Op op)) {
                    ops.add(v);
                    if (ops.size() > 4096) {
                        ops.clear();
                    }
                    continue;
                }
                try {
                    switch (op.v()) {
                        case "q" -> stack.push(st.copy());
                        case "Q" -> {
                            if (!stack.isEmpty()) {
                                st = stack.pop();
                            }
                        }
                        case "cm" -> {
                            if (ops.size() >= 6) {
                                st.ctm = mul(nums(ops, 6), st.ctm);
                            }
                        }
                        case "BT" -> {
                            tm = new double[] {1, 0, 0, 1, 0, 0};
                            tlm = tm.clone();
                        }
                        case "Tf" -> {
                            if (ops.size() >= 2) {
                                st.fs = num(ops.get(ops.size() - 1));
                                Object fn = ops.get(ops.size() - 2);
                                st.font = fontRes == null || !(fn instanceof Pdf.Name nm) ? null : font(fontRes.get(nm.v()));
                            }
                        }
                        case "Tc" -> st.tc = last(ops);
                        case "Tw" -> st.tw = last(ops);
                        case "Tz" -> st.th = last(ops) / 100.0;
                        case "TL" -> st.tl = last(ops);
                        case "Ts" -> st.rise = last(ops);
                        case "Td", "TD" -> {
                            if (ops.size() >= 2) {
                                double tx = num(ops.get(ops.size() - 2)), ty = num(ops.get(ops.size() - 1));
                                if (op.v().equals("TD")) {
                                    st.tl = -ty;
                                }
                                tlm = mul(new double[] {1, 0, 0, 1, tx, ty}, tlm);
                                tm = tlm.clone();
                            }
                        }
                        case "Tm" -> {
                            if (ops.size() >= 6) {
                                tlm = nums(ops, 6);
                                tm = tlm.clone();
                            }
                        }
                        case "T*" -> {
                            tlm = mul(new double[] {1, 0, 0, 1, 0, -st.tl}, tlm);
                            tm = tlm.clone();
                        }
                        case "Tj" -> {
                            if (!ops.isEmpty() && ops.get(ops.size() - 1) instanceof Pdf.Str s) {
                                tm = show(s.b, st, tm, marked);
                            }
                        }
                        case "'", "\"" -> {
                            if (op.v().equals("\"") && ops.size() >= 3) {
                                st.tw = num(ops.get(ops.size() - 3));
                                st.tc = num(ops.get(ops.size() - 2));
                            }
                            tlm = mul(new double[] {1, 0, 0, 1, 0, -st.tl}, tlm);
                            tm = tlm.clone();
                            if (!ops.isEmpty() && ops.get(ops.size() - 1) instanceof Pdf.Str s) {
                                tm = show(s.b, st, tm, marked);
                            }
                        }
                        case "TJ" -> {
                            if (!ops.isEmpty() && ops.get(ops.size() - 1) instanceof List<?> arr) {
                                for (Object a : arr) {
                                    if (a instanceof Pdf.Str s) {
                                        tm = show(s.b, st, tm, marked);
                                    } else if (a instanceof Number adj) {
                                        double tx = -adj.doubleValue() / 1000.0 * st.fs * st.th;
                                        tm = mul(new double[] {1, 0, 0, 1, tx, 0}, tm);
                                    }
                                }
                            }
                        }
                        case "Do" -> {
                            if (!ops.isEmpty() && ops.get(ops.size() - 1) instanceof Pdf.Name nm && xobj != null) {
                                doXObject(xobj.get(nm.v()), st, res, depth);
                            }
                        }
                        case "BI" -> {
                            skipInlineImage(lx);
                            imageArea += Math.abs(st.ctm[0] * st.ctm[3] - st.ctm[1] * st.ctm[2]);
                        }
                        case "BMC", "BDC" -> {
                            Object tag = ops.isEmpty() ? null : ops.get(op.v().equals("BMC") ? ops.size() - 1 : Math.max(0, ops.size() - 2));
                            marked.push(tag instanceof Pdf.Name nm && nm.v().equals("Artifact"));
                        }
                        case "EMC" -> {
                            if (!marked.isEmpty()) {
                                marked.pop();
                            }
                        }
                        default -> {
                        }
                    }
                } catch (RuntimeException ignored) {
                    // 연산자 하나 실패 — 계속
                }
                ops.clear();
            }
        }

        private PdfFont font(Object ref) {
            Object key = pdf.resolve(ref);
            if (key == null) {
                return null;
            }
            return fonts.computeIfAbsent(key, k -> {
                Map<String, Object> d = pdf.dict(k);
                return d == null ? null : new PdfFont(pdf, d);
            });
        }

        private double[] show(byte[] s, State st, double[] tm, Deque<Boolean> marked) {
            if (st.font == null) {
                return tm;
            }
            boolean artifact = marked.contains(Boolean.TRUE);
            for (PdfFont.Glyph g : st.font.decode(s)) {
                double[] trm = mul(new double[] {st.fs * st.th, 0, 0, st.fs, 0, st.rise}, mul(tm, st.ctm));
                double tx = (g.width() * st.fs + st.tc + (g.wordSpace() ? st.tw : 0)) * st.th;
                double[] m = mul(tm, st.ctm);
                double adv = tx * Math.hypot(m[0], m[1]);
                double size = Math.hypot(trm[2], trm[3]);
                int dir = (int) Math.round(Math.toDegrees(Math.atan2(trm[1], trm[0])) / 90.0) * 90;
                dir = ((dir % 360) + 360) % 360;
                double angle = Math.toDegrees(Math.atan2(trm[1], trm[0]));
                boolean skew = Math.abs(angle - Math.round(angle / 90.0) * 90) > 3;
                String t = g.text();
                if (t.indexOf('�') >= 0) {
                    unmapped++;
                }
                if (skew) {
                    rotatedDropped++;
                } else if (!t.isEmpty() && size > 0.5) {
                    glyphs.add(new G(t, trm[4], trm[5], adv, size, artifact, dir));
                }
                tm = mul(new double[] {1, 0, 0, 1, tx, 0}, tm);
            }
            return tm;
        }

        private void doXObject(Object ref, State st, Map<String, Object> parentRes, int depth) {
            Object o = pdf.resolve(ref);
            if (!(o instanceof Pdf.Stream s)) {
                return;
            }
            String sub = Pdf.name(s.dict.get("Subtype"));
            if ("Image".equals(sub)) {
                imageArea += Math.abs(st.ctm[0] * st.ctm[3] - st.ctm[1] * st.ctm[2]);
                return;
            }
            if (!"Form".equals(sub) || !formStack.add(s)) {
                return;
            }
            try {
                List<Object> mx = pdf.array(s.dict.get("Matrix"));
                double[] m = mx.size() == 6 ? new double[] {pdf.number(mx.get(0), 1), pdf.number(mx.get(1), 0), pdf.number(mx.get(2), 0),
                    pdf.number(mx.get(3), 1), pdf.number(mx.get(4), 0), pdf.number(mx.get(5), 0)} : new double[] {1, 0, 0, 1, 0, 0};
                Map<String, Object> res = pdf.dict(s.dict.get("Resources"));
                run(pdf.decode(s), res != null ? res : parentRes, mul(m, st.ctm), depth + 1);
            } catch (RuntimeException ignored) {
                // 깨진 묶음 — 건너뜀
            } finally {
                formStack.remove(s);
            }
        }

        /** BI … ID <이진 데이터> EI — 데이터 안의 바이트를 연산자로 읽지 않게 건너뛴다. */
        private static void skipInlineImage(Pdf.Lexer lx) {
            while (!lx.eof()) {
                Object v = lx.next();
                if (v instanceof Pdf.Op op && op.v().equals("ID")) {
                    break;
                }
            }
            lx.pos++;
            byte[] d = lx.d;
            for (int i = lx.pos; i + 2 < d.length; i++) {
                if (d[i] == 'E' && d[i + 1] == 'I' && (i == 0 || Pdf.isWs(d[i - 1])) && (i + 2 >= d.length || Pdf.isDelimOrWs(d[i + 2]))) {
                    lx.pos = i + 2;
                    return;
                }
            }
            lx.pos = d.length;
        }

        private static double num(Object o) {
            return o instanceof Number n ? n.doubleValue() : 0;
        }

        private static double last(List<Object> ops) {
            return ops.isEmpty() ? 0 : num(ops.get(ops.size() - 1));
        }

        private static double[] nums(List<Object> ops, int k) {
            double[] m = new double[k];
            for (int i = 0; i < k; i++) {
                m[i] = num(ops.get(ops.size() - k + i));
            }
            return m;
        }
    }

    static double[] mul(double[] a, double[] b) {
        return new double[] {
            a[0] * b[0] + a[1] * b[2], a[0] * b[1] + a[1] * b[3],
            a[2] * b[0] + a[3] * b[2], a[2] * b[1] + a[3] * b[3],
            a[4] * b[0] + a[5] * b[2] + b[4], a[4] * b[1] + a[5] * b[3] + b[5]};
    }

    // ================================================================== 배치 복원 (줄·단·표)

    static final class Seg {
        double x0, x1, size;
        final StringBuilder sb = new StringBuilder();
        G last;
    }

    static final class Ln {
        double y, size;
        List<Seg> segs = new ArrayList<>();
        boolean artifact, margin;
        int edge;

        double x0() {
            return segs.get(0).x0;
        }

        double x1() {
            return segs.get(segs.size() - 1).x1;
        }
    }

    /** 글자 → 줄 (쪽 하나). 반환: 글자 수. */
    static int layout(List<G> all, String loc, Extracted out) {
        if (all.isEmpty()) {
            return 0;
        }
        // 주된 글 방향으로 돌려 세운다 (가로로 눕힌 쪽)
        Map<Integer, Integer> dirs = new HashMap<>();
        all.forEach(g -> dirs.merge(g.dir, g.t.length(), Integer::sum));
        int dom = dirs.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
        List<G> gs = new ArrayList<>();
        for (G g : all) {
            if (g.dir != dom) {
                continue;
            }
            double r = Math.toRadians(-dom);
            double x = g.x * Math.cos(r) - g.y * Math.sin(r), y = g.x * Math.sin(r) + g.y * Math.cos(r);
            gs.add(new G(g.t, x, y, g.w, g.size, g.artifact, 0));
        }
        // 가짜 굵게(같은 글자를 살짝 비켜 두 번 찍기) 제거
        Set<String> seen = new HashSet<>();
        gs.removeIf(g -> !g.t.isBlank() && !seen.add(g.t + "@" + Math.round(g.x) + "," + Math.round(g.y)));
        boolean anyReal = gs.stream().anyMatch(g -> !g.artifact && !g.t.isBlank());
        if (anyReal) {
            // 꾸밈 요소로 표시된 글(태그 PDF 의 머리말·꼬리말·쪽번호) — 빼고, 뺀 줄을 기록
            java.util.TreeMap<Long, List<G>> art = new java.util.TreeMap<>();
            gs.stream().filter(g -> g.artifact && !g.t.isBlank()).forEach(g -> art.computeIfAbsent(Math.round(g.y), k -> new ArrayList<>()).add(g));
            for (List<G> row : art.values()) {
                row.sort(Comparator.comparingDouble(g -> g.x));
                StringBuilder sb = new StringBuilder();
                G last = null;
                for (G g : row) {
                    if (last != null && g.x - (last.x + Math.min(last.w, last.size)) > 0.22 * g.size) {
                        sb.append(' ');
                    }
                    sb.append(g.t);
                    last = g;
                }
                out.removedCount++;
                String t = sb.toString().strip();
                if (out.removed.size() < 8 && !t.isEmpty() && out.removed.stream().noneMatch(x -> TextCleaner.norm(x).equals(TextCleaner.norm(t)))) {
                    out.removed.add(t);
                }
            }
            gs.removeIf(g -> g.artifact);
        }
        gs.sort(Comparator.comparingDouble((G g) -> -g.y).thenComparingDouble(g -> g.x));
        // 기준선이 가까운 글자끼리 한 줄
        List<Ln> lines = new ArrayList<>();
        List<List<G>> members = new ArrayList<>();
        for (G g : gs) {
            Ln cur = lines.isEmpty() ? null : lines.get(lines.size() - 1);
            if (cur != null && Math.abs(cur.y - g.y) <= 0.45 * Math.max(cur.size, g.size)) {
                members.get(members.size() - 1).add(g);
                if (g.size > cur.size && !g.t.isBlank()) {
                    cur.size = g.size;
                }
            } else {
                Ln l = new Ln();
                l.y = g.y;
                l.size = g.size;
                lines.add(l);
                List<G> m = new ArrayList<>();
                m.add(g);
                members.add(m);
            }
        }
        for (List<G> m : members) {
            m.sort(Comparator.comparingDouble(g -> g.x));
        }
        // 머리말·꼬리말 띠 — 쪽 맨 위·아래에서 본문과 크게 떨어진 줄 (단 나누기에서 뺌)
        List<Double> gaps = new ArrayList<>();
        for (int k = 0; k + 1 < lines.size(); k++) {
            gaps.add(lines.get(k).y - lines.get(k + 1).y);
        }
        gaps.sort(Double::compare);
        double med = gaps.isEmpty() ? 12 : gaps.get(gaps.size() / 2);
        int topEnd = -1, botStart = lines.size();
        for (int k = 0; k < Math.min(3, lines.size() - 1); k++) {
            if (lines.get(k).y - lines.get(k + 1).y > 2.2 * med) {
                topEnd = k;
            }
        }
        for (int k = lines.size() - 1; k > Math.max(topEnd + 1, lines.size() - 4); k--) {
            if (lines.get(k - 1).y - lines.get(k).y > 2.2 * med) {
                botStart = k;
            }
        }
        for (int k = 0; k < lines.size(); k++) {
            lines.get(k).margin = k <= topEnd || k >= botStart;
        }
        // 단 경계 — 본문 줄의 글자가 거의 지나가지 않는 세로 띠
        double left = gs.stream().mapToDouble(g -> g.x).min().orElse(0);
        double right = gs.stream().mapToDouble(g -> g.x + Math.min(g.w, g.size)).max().orElse(0);
        List<List<G>> body = new ArrayList<>();
        for (int k = 0; k < lines.size(); k++) {
            if (!lines.get(k).margin) {
                body.add(members.get(k));
            }
        }
        double gutter = gutterByCoverage(body, left, right);
        for (int k = 0; k < lines.size(); k++) {
            segments(lines.get(k), members.get(k), lines.get(k).margin ? -1 : gutter);
        }
        if (gutter >= 0 && !columnLike(lines, gutter, right - left)) {   // 표의 빈 칸 줄기였음 — 단 나누기 취소
            gutter = -1;
            for (int k = 0; k < lines.size(); k++) {
                lines.get(k).segs.clear();
                segments(lines.get(k), members.get(k), -1);
            }
        }
        lines.removeIf(l -> l.segs.isEmpty());
        if (lines.isEmpty()) {
            return 0;
        }
        for (int k = 0; k < lines.size(); k++) {   // 위·아래에서 몇 번째 줄 (lines 는 위→아래 정렬)
            if (k < TextCleaner.EDGE) {
                lines.get(k).edge = k + 1;
            } else if (k >= lines.size() - TextCleaner.EDGE) {
                lines.get(k).edge = -(lines.size() - k);
            }
        }
        left = lines.stream().mapToDouble(Ln::x0).min().orElse(0);
        right = lines.stream().mapToDouble(Ln::x1).max().orElse(0);
        double bodySize = medianSize(lines);
        List<Extracted.Line> result = new ArrayList<>();
        int chars = 0;
        int i = 0;
        final double gx = gutter;
        java.util.function.Predicate<Ln> spanning = l -> gx < 0 || l.margin || crosses(l, gx);
        while (i < lines.size()) {
            if (spanning.test(lines.get(i))) {
                int j = i;
                List<List<Seg>> rows = new ArrayList<>();
                List<Ln> ls = new ArrayList<>();
                while (j < lines.size() && spanning.test(lines.get(j))) {
                    rows.add(lines.get(j).segs);
                    ls.add(lines.get(j));
                    j++;
                }
                chars += emit(rows, ls, left, right, bodySize, loc, result);
                i = j;
                continue;
            }
            // 2단 구간 — 왼쪽 단을 끝까지 읽고 오른쪽 단
            int j = i;
            while (j < lines.size() && !spanning.test(lines.get(j))) {
                j++;
            }
            List<List<Seg>> l1 = new ArrayList<>(), r1 = new ArrayList<>();
            List<Ln> lo = new ArrayList<>(), ro = new ArrayList<>();
            for (int k = i; k < j; k++) {
                List<Seg> sa = new ArrayList<>(), sb = new ArrayList<>();
                for (Seg sg : lines.get(k).segs) {
                    (sg.x1 <= gx + 0.5 ? sa : sb).add(sg);
                }
                if (!sa.isEmpty()) {
                    l1.add(sa);
                    lo.add(lines.get(k));
                }
                if (!sb.isEmpty()) {
                    r1.add(sb);
                    ro.add(lines.get(k));
                }
            }
            chars += emit(l1, lo, left, gx, bodySize, loc, result);
            chars += emit(r1, ro, gx, right, bodySize, loc, result);
            i = j;
        }
        out.lines.addAll(result);
        return chars;
    }

    /** 글자 사이 간격으로 띄어쓰기·칸(표) 나누기. */
    private static void segments(Ln line, List<G> gs, double gutter) {
        Seg cur = null;
        for (G g : gs) {
            if (g.t.isBlank()) {
                if (cur != null && cur.sb.length() > 0 && cur.sb.charAt(cur.sb.length() - 1) != ' ') {
                    cur.sb.append(' ');
                    cur.x1 = Math.max(cur.x1, g.x + g.w);
                }
                continue;
            }
            double sz = Math.max(g.size, 1);
            if (cur != null) {
                double gap = g.x - cur.x1;
                boolean acrossGutter = gutter >= 0 && cur.last != null && cur.last.x < gutter && g.x >= gutter;
                if (gap > 2.2 * sz || acrossGutter) {
                    line.segs.add(cur);
                    cur = null;
                } else if (gap > 0.22 * sz && cur.sb.length() > 0 && cur.sb.charAt(cur.sb.length() - 1) != ' ') {
                    cur.sb.append(' ');
                }
            }
            if (cur == null) {
                cur = new Seg();
                cur.x0 = g.x;
                cur.x1 = g.x;
                cur.size = g.size;
            }
            cur.sb.append(g.t);
            cur.x1 = Math.max(cur.x1, g.x + Math.max(Math.min(g.w, g.size * 1.1), 0));
            cur.size = Math.max(cur.size, g.size);
            cur.last = g;
        }
        if (cur != null) {
            line.segs.add(cur);
        }
        line.segs.removeIf(s -> s.sb.toString().isBlank());
    }

    /** 2단 경계 x — 없으면 -1. 본문 줄 대부분이 비워 둔 세로 띠(폭 6pt 이상)를 쪽 가운데 40% 안에서 찾는다. */
    static double gutterByCoverage(List<List<G>> body, double left, double right) {
        double w = right - left;
        if (w < 150 || body.size() < 8) {
            return -1;
        }
        int bins = (int) Math.ceil(w) + 2;
        int[] cover = new int[bins];
        int n = 0;
        for (List<G> line : body) {
            boolean[] mark = new boolean[bins];
            boolean any = false;
            for (G g : line) {
                if (g.t.isBlank()) {
                    continue;
                }
                any = true;
                int from = (int) Math.max(0, Math.floor(g.x - left)), to = (int) Math.min(bins - 1, Math.ceil(g.x + Math.min(g.w, g.size) - left));
                for (int b = from; b <= to; b++) {
                    mark[b] = true;
                }
            }
            if (any) {
                n++;
                for (int b = 0; b < bins; b++) {
                    if (mark[b]) {
                        cover[b]++;
                    }
                }
            }
        }
        int thr = Math.max(1, (int) (0.04 * n));
        int lo = (int) (0.3 * w), hi = (int) (0.7 * w);
        int bestStart = -1, bestLen = 0;
        for (int b = lo; b <= hi; b++) {
            if (cover[b] <= thr) {
                int e = b;
                while (e + 1 < bins && cover[e + 1] <= thr) {
                    e++;
                }
                int st = b;
                while (st - 1 >= 0 && cover[st - 1] <= thr) {
                    st--;
                }
                if (e - st + 1 > bestLen) {
                    bestLen = e - st + 1;
                    bestStart = st;
                }
                b = e;
            }
        }
        if (Boolean.getBoolean("ripple.pdfdebug")) {
            System.err.printf("gutter: n=%d thr=%d best=%d len=%d left=%.0f w=%.0f cover[lo..hi]=%s%n", n, thr, bestStart, bestLen, left, w,
                    java.util.Arrays.toString(java.util.Arrays.copyOfRange(cover, lo, Math.min(hi, lo + 260))));
        }
        if (bestLen < 6 || bestLen > 0.3 * w) {
            return -1;
        }
        double gx = left + bestStart + bestLen / 2.0;
        int onLeft = 0, onRight = 0;
        for (List<G> line : body) {
            boolean a = false, c = false;
            for (G g : line) {
                if (g.t.isBlank()) {
                    continue;
                }
                if (g.x < gx) {
                    a = true;
                } else {
                    c = true;
                }
            }
            onLeft += a ? 1 : 0;
            onRight += c ? 1 : 0;
        }
        return onLeft >= 0.3 * n && onRight >= 0.3 * n ? gx : -1;
    }

    /** 단으로 나눈 결과가 글 단(한쪽에 한 덩어리, 양쪽 모두 넓음)인가 — 표라면 거짓. */
    private static boolean columnLike(List<Ln> lines, double gx, double w) {
        int nl = 0, nr = 0, onel = 0, oner = 0;
        double lw = 0, rw = 0;
        for (Ln l : lines) {
            if (l.margin || crosses(l, gx)) {
                continue;
            }
            double a0 = Double.MAX_VALUE, a1 = -1, b0 = Double.MAX_VALUE, b1 = -1;
            int na = 0, nb = 0;
            for (Seg sg : l.segs) {
                if (sg.x1 <= gx + 0.5) {
                    a0 = Math.min(a0, sg.x0);
                    a1 = Math.max(a1, sg.x1);
                    na++;
                } else {
                    b0 = Math.min(b0, sg.x0);
                    b1 = Math.max(b1, sg.x1);
                    nb++;
                }
            }
            if (na > 0) {
                nl++;
                lw += a1 - a0;
                onel += na == 1 ? 1 : 0;
            }
            if (nb > 0) {
                nr++;
                rw += b1 - b0;
                oner += nb == 1 ? 1 : 0;
            }
        }
        return nl >= 4 && nr >= 4 && onel >= 0.7 * nl && oner >= 0.7 * nr && lw / nl >= 0.2 * w && rw / nr >= 0.2 * w;
    }

    private static boolean crosses(Ln l, double x) {
        for (Seg s : l.segs) {
            if (s.x0 < x - 0.5 && s.x1 > x + 0.5) {
                return true;
            }
        }
        return false;
    }

    private static double medianSize(List<Ln> lines) {
        List<Double> sizes = new ArrayList<>();
        for (Ln l : lines) {
            for (Seg s : l.segs) {
                for (int k = 0; k < s.sb.length(); k++) {
                    sizes.add(s.size);
                }
            }
        }
        sizes.sort(Double::compare);
        return sizes.isEmpty() ? 10 : sizes.get(sizes.size() / 2);
    }

    /** 한 단(또는 전체 폭)의 줄들을 내보낸다. wrapped = 단 오른쪽 끝 가까이까지 차서 다음 줄로 이어질 수 있는 줄 (진짜 이어지는지는 TextCleaner 가 다음 줄 첫 어절 폭과 견줘 정한다). */
    private static int emit(List<List<Seg>> rows, List<Ln> lns, double colLeft, double colRight, double body, String loc,
                            List<Extracted.Line> out) {
        int chars = 0;
        double right = -1;
        for (List<Seg> r : rows) {
            right = Math.max(right, r.get(r.size() - 1).x1);
        }
        if (rows.size() < 3) {
            right = colRight;
        }
        for (int k = 0; k < rows.size(); k++) {
            List<Seg> r = rows.get(k);
            Ln ln = lns.get(k);
            List<String> parts = new ArrayList<>();
            for (Seg s : r) {
                parts.add(fix(s.sb.toString()));
            }
            String text = String.join(" | ", parts).strip();
            if (text.isEmpty()) {
                continue;
            }
            chars += text.replaceAll("\\s", "").length();
            double size = r.stream().mapToDouble(s -> s.size).max().orElse(body);
            Extracted.Kind kind;
            int level = 0;
            if (r.size() > 1) {
                kind = Extracted.Kind.ROW;
            } else if (size >= 1.25 * body && text.length() <= 80) {
                kind = Extracted.Kind.HEADING;
                level = size >= 1.6 * body ? 1 : 2;
            } else {
                kind = Extracted.Kind.TEXT;
            }
            boolean wrapped = kind == Extracted.Kind.TEXT && r.get(r.size() - 1).x1 >= right - WRAP_SLACK * size;
            // 다음 줄과 간격이 크면 문단이 끝난 것
            if (wrapped && k + 1 < rows.size()) {
                double gap = ln.y - lns.get(k + 1).y;
                if (gap > 1.9 * size) {
                    wrapped = false;
                }
            }
            double slack = Math.max(0, (right - r.get(r.size() - 1).x1) / size);
            out.add(new Extracted.Line(text, loc, kind, level, wrapped, ln.y, edgeRank(ln), ln.margin, slack));
        }
        return chars;
    }

    /** 줄 끝에서 단 오른쪽 끝까지 이만큼(글자 크기 단위)보다 적게 남았으면 이어지는 줄 후보 — 어절 단위 줄바꿈은 긴 어절 하나만큼 비기도 한다. */
    static final double WRAP_SLACK = 8;

    private static int edgeRank(Ln l) {
        return l.edge;
    }

    /** 합자·호환 자모 정리 + NFC (한글 자모가 따로 찍힌 PDF). */
    static String fix(String s) {
        s = s.replace("ﬀ", "ff").replace("ﬁ", "fi").replace("ﬂ", "fl").replace("ﬃ", "ffi").replace("ﬄ", "ffl")
                .replace(' ', ' ');
        s = Normalizer.normalize(s, Normalizer.Form.NFC);
        return s.replaceAll(" {2,}", " ");
    }
}
