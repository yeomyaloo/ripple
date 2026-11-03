package com.ripple.ingest;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PDF 글꼴 — 글자 코드 → 유니코드 · 폭.
 * 우선순위: ToUnicode 표 → 인코딩 이름(UHC·UCS2) → 차이표(Differences)의 글리프 이름 → 기본 인코딩 → 내장 TrueType 의 cmap 역추적.
 * 끝내 모르면 U+FFFD (깨짐 비율로 셈 — 지어내지 않는다).
 */
final class PdfFont {

    record Glyph(String text, double width, boolean wordSpace) {
    }

    private final Map<Integer, String> toUni = new HashMap<>();
    private final List<int[]> spaces = new ArrayList<>();   // {길이, 하한, 상한} 코드 공간
    private final Map<Integer, Double> widths = new HashMap<>();
    private Map<Integer, Integer> gidToUni;                 // 내장 TrueType cmap 역방향
    private String[] simple;                                  // 1바이트 글꼴의 기본 인코딩
    private Charset multiByte;                                // UHC 등 이름 있는 CMap
    private boolean utf16Codes;
    private final boolean composite;
    private double defaultWidth = 500;
    private double scale = 1;                                 // Type3 FontMatrix 보정
    final String baseFont;

    PdfFont(Pdf pdf, Map<String, Object> d) {
        String subtype = Pdf.name(d.get("Subtype"));
        composite = "Type0".equals(subtype);
        baseFont = String.valueOf(Pdf.name(d.get("BaseFont")));
        Object tu = pdf.resolve(d.get("ToUnicode"));
        if (tu instanceof Pdf.Stream s) {
            try {
                parseCMap(pdf.decode(s));
            } catch (RuntimeException ignored) {
                // 깨진 ToUnicode — 다른 방법으로
            }
        }
        if (composite) {
            String enc = Pdf.name(pdf.resolve(d.get("Encoding")));
            if (enc == null) {
                Map<String, Object> em = pdf.dict(d.get("Encoding"));   // 내장 CMap 스트림 — 이름만 본다
                enc = em == null ? "Identity-H" : String.valueOf(Pdf.name(em.get("CMapName")));
            }
            if (enc.contains("UHC") || enc.contains("KSC") || enc.contains("EUC")) {
                multiByte = TextDecode.MS949;
                if (spaces.isEmpty()) {
                    spaces.add(new int[] {1, 0x00, 0x80});
                    spaces.add(new int[] {2, 0x8100, 0xFEFF});
                }
            } else if (enc.contains("UCS2") || enc.contains("UTF16")) {
                utf16Codes = true;
            }
            if (spaces.isEmpty()) {
                spaces.add(new int[] {2, 0, 0xFFFF});
            }
            List<Object> desc = pdf.array(d.get("DescendantFonts"));
            Map<String, Object> cid = desc.isEmpty() ? null : pdf.dict(desc.get(0));
            defaultWidth = 1000;
            if (cid != null) {
                defaultWidth = pdf.number(cid.get("DW"), 1000);
                List<Object> w = pdf.array(cid.get("W"));
                for (int i = 0; i < w.size(); ) {
                    Object a = pdf.resolve(w.get(i));
                    Object b = i + 1 < w.size() ? pdf.resolve(w.get(i + 1)) : null;
                    if (a instanceof Number first && b instanceof List<?> arr) {
                        for (int k = 0; k < arr.size(); k++) {
                            widths.put(first.intValue() + k, pdf.number(arr.get(k), defaultWidth));
                        }
                        i += 2;
                    } else if (a instanceof Number lo && b instanceof Number hi && i + 2 < w.size()) {
                        double wv = pdf.number(w.get(i + 2), defaultWidth);
                        for (int c = lo.intValue(); c <= hi.intValue() && c - lo.intValue() < 65536; c++) {
                            widths.put(c, wv);
                        }
                        i += 3;
                    } else {
                        i++;
                    }
                }
                if (toUni.isEmpty() && multiByte == null && !utf16Codes) {
                    gidToUni = embeddedCmap(pdf, cid);
                }
            }
        } else {
            simple = baseEncoding(pdf, d, subtype);
            int first = Pdf.num(pdf.resolve(d.get("FirstChar")), 0);
            List<Object> w = pdf.array(d.get("Widths"));
            Map<String, Object> fd = pdf.dict(d.get("FontDescriptor"));
            defaultWidth = fd == null ? guessWidth(baseFont) : pdf.number(fd.get("MissingWidth"), pdf.number(fd.get("AvgWidth"), guessWidth(baseFont)));
            if (defaultWidth <= 0) {
                defaultWidth = guessWidth(baseFont);
            }
            if ("Type3".equals(subtype)) {
                List<Object> fm = pdf.array(d.get("FontMatrix"));
                scale = fm.isEmpty() ? 1 : pdf.number(fm.get(0), 0.001) * 1000;
            }
            for (int k = 0; k < w.size(); k++) {
                widths.put(first + k, pdf.number(w.get(k), defaultWidth) * scale);
            }
        }
    }

    /** 문자열 바이트 → 글리프들. */
    List<Glyph> decode(byte[] b) {
        List<Glyph> out = new ArrayList<>();
        int i = 0;
        while (i < b.length) {
            int len = composite ? codeLength(b, i) : 1;
            int code = 0;
            for (int k = 0; k < len && i + k < b.length; k++) {
                code = (code << 8) | (b[i + k] & 0xFF);
            }
            String t = unicode(code, b, i, len);
            Double w = widths.get(widthKey(code, t));
            out.add(new Glyph(t, (w == null ? defaultWidth : w) / 1000.0, len == 1 && code == 32));
            i += len;
        }
        return out;
    }

    /**
     * 폭 표의 열쇠 = CID. Identity 는 코드 = CID. 이름 있는 CMap(UCS2·UHC)은 코드 ≠ CID 라 정확히 모르므로,
     * 한·중·일 Adobe 글자 모음 공통 규칙(CID 1~95 = ASCII 0x20~0x7E)만 써서 영문·숫자 폭을 맞추고 나머지는 기본 폭.
     */
    private int widthKey(int code, String t) {
        if (!composite || (multiByte == null && !utf16Codes)) {
            return code;
        }
        if (t.length() == 1 && t.charAt(0) >= 0x20 && t.charAt(0) <= 0x7E) {
            return t.charAt(0) - 31;
        }
        return -1;
    }

    private int codeLength(byte[] b, int i) {
        for (int len = 1; len <= 4; len++) {
            if (i + len > b.length) {
                break;
            }
            int code = 0;
            for (int k = 0; k < len; k++) {
                code = (code << 8) | (b[i + k] & 0xFF);
            }
            for (int[] r : spaces) {
                if (r[0] == len && code >= r[1] && code <= r[2]) {
                    return len;
                }
            }
        }
        return Math.min(2, b.length - i);
    }

    private String unicode(int code, byte[] b, int at, int len) {
        String t = toUni.get(code);
        if (t != null) {
            return t;
        }
        if (composite) {
            if (multiByte != null) {
                String s = new String(b, at, len, multiByte);
                return s.contains("�") ? "�" : s;
            }
            if (utf16Codes) {
                return new String(b, at, len, StandardCharsets.UTF_16BE);
            }
            if (gidToUni != null) {
                Integer u = gidToUni.get(code);
                if (u != null) {
                    return new String(Character.toChars(u));
                }
            }
            return "�";
        }
        String s = simple == null || code > 255 ? null : simple[code];
        return s == null ? "�" : s;
    }

    // ------------------------------------------------------------------ ToUnicode CMap

    private void parseCMap(byte[] data) {
        Pdf.Lexer lx = new Pdf.Lexer(data, 0);
        List<Object> ops = new ArrayList<>();
        while (!lx.eof()) {
            Object v;
            try {
                v = lx.next();
            } catch (RuntimeException e) {
                break;
            }
            if (v instanceof Pdf.Op op) {
                switch (op.v()) {
                    case "endcodespacerange" -> {
                        for (int k = 0; k + 1 < ops.size(); k += 2) {
                            if (ops.get(k) instanceof Pdf.Str lo && ops.get(k + 1) instanceof Pdf.Str hi) {
                                spaces.add(new int[] {lo.b.length, toInt(lo.b), toInt(hi.b)});
                            }
                        }
                    }
                    case "endbfchar" -> {
                        for (int k = 0; k + 1 < ops.size(); k += 2) {
                            if (ops.get(k) instanceof Pdf.Str src) {
                                Object dst = ops.get(k + 1);
                                String u = dst instanceof Pdf.Str ds ? utf16(ds.b) : dst instanceof Pdf.Name n ? glyphName(n.v()) : null;
                                if (u != null) {
                                    toUni.put(toInt(src.b), u);
                                }
                            }
                        }
                    }
                    case "endbfrange" -> {
                        for (int k = 0; k + 2 < ops.size(); k += 3) {
                            if (!(ops.get(k) instanceof Pdf.Str lo) || !(ops.get(k + 1) instanceof Pdf.Str hi)) {
                                continue;
                            }
                            int a = toInt(lo.b), z = toInt(hi.b);
                            if (z - a > 65535 || z < a) {
                                continue;
                            }
                            Object dst = ops.get(k + 2);
                            if (dst instanceof Pdf.Str ds) {
                                byte[] base = ds.b.clone();
                                for (int c = a; c <= z; c++) {
                                    toUni.put(c, utf16(base));
                                    inc(base);
                                }
                            } else if (dst instanceof List<?> arr) {
                                for (int c = a; c <= z && c - a < arr.size(); c++) {
                                    if (arr.get(c - a) instanceof Pdf.Str s) {
                                        toUni.put(c, utf16(s.b));
                                    }
                                }
                            }
                        }
                    }
                    case "endcidchar", "endcidrange" -> {
                        // CID 매핑 — 유니코드가 아님 (무시)
                    }
                    default -> {
                    }
                }
                ops.clear();
            } else {
                ops.add(v);
            }
        }
    }

    private static void inc(byte[] b) {
        for (int i = b.length - 1; i >= 0; i--) {
            if (++b[i] != 0) {
                return;
            }
        }
    }

    private static int toInt(byte[] b) {
        int v = 0;
        for (int i = 0; i < Math.min(4, b.length); i++) {
            v = (v << 8) | (b[i] & 0xFF);
        }
        return v;
    }

    private static String utf16(byte[] b) {
        if (b.length == 1) {
            return String.valueOf((char) (b[0] & 0xFF));
        }
        String s = new String(b, StandardCharsets.UTF_16BE);
        return s.replace("\u0000", "");
    }

    // ------------------------------------------------------------------ 1바이트 글꼴 인코딩

    private static String[] baseEncoding(Pdf pdf, Map<String, Object> d, String subtype) {
        String[] map = new String[256];
        Object enc = pdf.resolve(d.get("Encoding"));
        String baseName = Pdf.name(enc);
        Map<String, Object> encDict = enc instanceof Map ? pdf.dict(enc) : null;
        if (encDict != null) {
            baseName = Pdf.name(encDict.get("BaseEncoding"));
        }
        Charset cs = "MacRomanEncoding".equals(baseName) ? Charset.forName("x-MacRoman") : Charset.forName("windows-1252");
        boolean symbolic = String.valueOf(Pdf.name(d.get("BaseFont"))).matches(".*(Symbol|Dingbats|Wingdings).*");
        for (int c = 0; c < 256; c++) {
            if (symbolic && encDict == null) {
                break;
            }
            if (c < 32) {
                continue;
            }
            String s = new String(new byte[] {(byte) c}, cs);
            if (!s.equals("�") && !s.equals("?")) {
                map[c] = s;
            } else if (c == '?') {
                map[c] = "?";
            }
        }
        if ("StandardEncoding".equals(baseName) || (baseName == null && !"TrueType".equals(subtype))) {
            map[0x27] = "’";
            map[0x60] = "‘";
        }
        if (encDict != null) {
            List<Object> diff = pdf.array(encDict.get("Differences"));
            int code = 0;
            for (Object o : diff) {
                o = pdf.resolve(o);
                if (o instanceof Number n) {
                    code = n.intValue();
                } else if (o instanceof Pdf.Name n) {
                    if (code >= 0 && code < 256) {
                        map[code] = glyphName(n.v());
                    }
                    code++;
                }
            }
        }
        return map;
    }

    private static final Map<String, String> AGL = new HashMap<>();

    static {
        String[] pairs = {
            "space", " ", "exclam", "!", "quotedbl", "\"", "numbersign", "#", "dollar", "$", "percent", "%", "ampersand", "&",
            "quotesingle", "'", "quoteright", "’", "quoteleft", "‘", "parenleft", "(", "parenright", ")", "asterisk", "*",
            "plus", "+", "comma", ",", "hyphen", "-", "minus", "−", "period", ".", "slash", "/", "colon", ":", "semicolon", ";",
            "less", "<", "equal", "=", "greater", ">", "question", "?", "at", "@", "bracketleft", "[", "backslash", "\\",
            "bracketright", "]", "asciicircum", "^", "underscore", "_", "grave", "`", "braceleft", "{", "bar", "|", "braceright", "}",
            "asciitilde", "~", "bullet", "•", "endash", "–", "emdash", "—", "quotedblleft", "“",
            "quotedblright", "”", "ellipsis", "…", "fi", "fi", "fl", "fl", "ff", "ff", "ffi", "ffi", "ffl", "ffl",
            "copyright", "©", "registered", "®", "trademark", "™", "degree", "°", "periodcentered", "·",
            "middot", "·", "nbspace", " ", "nonbreakingspace", " ", "zero", "0", "one", "1", "two", "2", "three", "3", "four", "4",
            "five", "5", "six", "6", "seven", "7", "eight", "8", "nine", "9", "dagger", "†", "section", "§",
            "paragraph", "¶", "multiply", "×", "divide", "÷", "plusminus", "±", "Euro", "€", "won", "₩",
            "yen", "¥", "cent", "¢", "sterling", "£", "guillemotleft", "«", "guillemotright", "»",
            "quotesinglbase", "‚", "quotedblbase", "„", "arrowright", "→", "arrowleft", "←", "checkmark", "✓"};
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            AGL.put(pairs[i], pairs[i + 1]);
        }
    }

    static String glyphName(String n) {
        String base = n.contains(".") ? n.substring(0, n.indexOf('.')) : n;
        if (base.length() == 1 && Character.isLetter(base.charAt(0))) {
            return base;
        }
        String t = AGL.get(base);
        if (t != null) {
            return t;
        }
        try {
            if (base.matches("uni([0-9A-Fa-f]{4})+")) {
                StringBuilder sb = new StringBuilder();
                for (int i = 3; i + 4 <= base.length(); i += 4) {
                    sb.append((char) Integer.parseInt(base.substring(i, i + 4), 16));
                }
                return sb.toString();
            }
            if (base.matches("u[0-9A-Fa-f]{4,6}")) {
                return new String(Character.toChars(Integer.parseInt(base.substring(1), 16)));
            }
        } catch (RuntimeException ignored) {
            // 이상한 이름
        }
        return null;
    }

    private static double guessWidth(String baseFont) {
        String f = baseFont.toLowerCase();
        return f.contains("courier") || f.contains("mono") ? 600 : f.contains("times") ? 480 : 520;
    }

    // ------------------------------------------------------------------ 내장 TrueType 역추적 (ToUnicode 가 없을 때)

    private static Map<Integer, Integer> embeddedCmap(Pdf pdf, Map<String, Object> cid) {
        Map<String, Object> fd = pdf.dict(cid.get("FontDescriptor"));
        Object ff = fd == null ? null : pdf.resolve(fd.get("FontFile2"));
        if (!(ff instanceof Pdf.Stream s)) {
            return null;
        }
        try {
            byte[] f = pdf.decode(s);
            Map<Integer, Integer> gidToUni = trueTypeReverseCmap(f);
            if (gidToUni == null || gidToUni.isEmpty()) {
                return null;
            }
            Object c2g = pdf.resolve(cid.get("CIDToGIDMap"));
            if (c2g instanceof Pdf.Stream m) {      // CID → GID 표가 따로 있음
                byte[] t = pdf.decode(m);
                Map<Integer, Integer> out = new HashMap<>();
                for (int c = 0; c * 2 + 1 < t.length; c++) {
                    int g = ((t[c * 2] & 0xFF) << 8) | (t[c * 2 + 1] & 0xFF);
                    Integer u = gidToUni.get(g);
                    if (u != null) {
                        out.put(c, u);
                    }
                }
                return out;
            }
            return gidToUni;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** TrueType 'cmap' (3,1)·(3,10)·(0,x) 표의 format 4·12 를 거꾸로 — 글리프 번호 → 유니코드. */
    static Map<Integer, Integer> trueTypeReverseCmap(byte[] f) {
        ByteBuffer b = ByteBuffer.wrap(f);
        int numTables = b.getShort(4) & 0xFFFF;
        int cmap = -1;
        for (int i = 0; i < numTables; i++) {
            int rec = 12 + i * 16;
            if (rec + 16 > f.length) {
                return null;
            }
            String tag = new String(f, rec, 4, StandardCharsets.ISO_8859_1);
            if (tag.equals("cmap")) {
                cmap = b.getInt(rec + 8);
            }
        }
        if (cmap < 0) {
            return null;
        }
        int n = b.getShort(cmap + 2) & 0xFFFF;
        int best = -1, bestScore = -1;
        for (int i = 0; i < n; i++) {
            int rec = cmap + 4 + i * 8;
            int pid = b.getShort(rec) & 0xFFFF, eid = b.getShort(rec + 2) & 0xFFFF;
            int off = cmap + b.getInt(rec + 4);
            int score = pid == 3 && eid == 10 ? 3 : pid == 3 && eid == 1 ? 2 : pid == 0 ? 1 : -1;
            if (score > bestScore) {
                bestScore = score;
                best = off;
            }
        }
        if (best < 0) {
            return null;
        }
        Map<Integer, Integer> out = new HashMap<>();
        int format = b.getShort(best) & 0xFFFF;
        if (format == 4) {
            int segX2 = b.getShort(best + 6) & 0xFFFF;
            int ends = best + 14, starts = ends + segX2 + 2, deltas = starts + segX2, ranges = deltas + segX2;
            for (int s = 0; s < segX2 / 2; s++) {
                int end = b.getShort(ends + s * 2) & 0xFFFF, start = b.getShort(starts + s * 2) & 0xFFFF;
                int delta = b.getShort(deltas + s * 2), ro = b.getShort(ranges + s * 2) & 0xFFFF;
                for (int c = start; c <= end && c != 0xFFFF; c++) {
                    int g;
                    if (ro == 0) {
                        g = (c + delta) & 0xFFFF;
                    } else {
                        int at = ranges + s * 2 + ro + (c - start) * 2;
                        if (at + 2 > f.length) {
                            continue;
                        }
                        g = b.getShort(at) & 0xFFFF;
                        if (g != 0) {
                            g = (g + delta) & 0xFFFF;
                        }
                    }
                    if (g != 0) {
                        out.putIfAbsent(g, c);
                    }
                }
            }
        } else if (format == 12) {
            long groups = b.getInt(best + 12) & 0xFFFFFFFFL;
            for (long gi = 0; gi < groups && gi < 100000; gi++) {
                int rec = (int) (best + 16 + gi * 12);
                int sc = b.getInt(rec), ec = b.getInt(rec + 4), sg = b.getInt(rec + 8);
                for (int c = sc; c <= ec && c - sc < 70000; c++) {
                    out.putIfAbsent(sg + (c - sc), c);
                }
            }
        }
        return out;
    }
}
