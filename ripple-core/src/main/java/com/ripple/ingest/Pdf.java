package com.ripple.ingest;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * PDF 객체 읽기 — 외부 라이브러리 없음.
 * 상호참조표(xref)를 믿지 않고 파일 전체에서 "N G obj" 를 차례로 훑어 객체를 모은다 (xref 가 깨지거나 잘린 파일도 읽힘).
 * 나중에 나온 같은 번호 객체가 앞의 것을 덮는다 (증분 저장). 객체 스트림(ObjStm)·필터(Flate·LZW·ASCIIHex·ASCII85) 지원.
 */
final class Pdf {

    // ------------------------------------------------------------------ 값 형식

    record Name(String v) {
        @Override
        public String toString() {
            return "/" + v;
        }
    }

    record Ref(int num, int gen) {
    }

    /** 문자열 — 바이트 그대로 (글꼴 인코딩에 따라 해석). */
    static final class Str {
        byte[] b;

        Str(byte[] b) {
            this.b = b;
        }

        String latin() {
            return new String(b, StandardCharsets.ISO_8859_1);
        }

        /** 문서 정보용 글자 — UTF-16(BOM) 또는 PDFDocEncoding(≈Latin-1). */
        String text() {
            if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) {
                return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
            }
            if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
                return new String(b, 3, b.length - 3, StandardCharsets.UTF_8);
            }
            return latin();
        }
    }

    /** 스트림 — 사전 + 원본(필터 적용 전) 바이트. */
    static final class Stream {
        final Map<String, Object> dict;
        byte[] raw;

        Stream(Map<String, Object> dict, byte[] raw) {
            this.dict = dict;
            this.raw = raw;
        }
    }

    /** 연산자 (내용 스트림용). */
    record Op(String v) {
    }

    // ------------------------------------------------------------------ 문서

    final byte[] data;
    final Map<Integer, Object> objects = new HashMap<>();
    final Map<Integer, Integer> gens = new HashMap<>();
    final List<Map<String, Object>> trailers = new ArrayList<>();
    final List<String> notes = new ArrayList<>();
    PdfCrypt crypt;
    boolean truncated;

    Pdf(byte[] data) {
        this.data = data;
        scan();
        crypt = PdfCrypt.from(this);
        if (crypt != null && crypt.ok) {
            for (var e : objects.entrySet()) {
                if (e.getValue() != crypt.encryptDict && e.getValue() != crypt.encryptStreamSkip) {
                    crypt.decryptObject(e.getValue(), e.getKey(), gens.getOrDefault(e.getKey(), 0));
                }
            }
        }
        expandObjectStreams();
    }

    private void scan() {
        int n = data.length;
        int i = 0;
        boolean sawEof;
        int tr = indexOf("trailer", 0);
        while (i < n) {
            int p = findObjHeader(i);
            if (tr >= 0 && tr < i) {
                tr = indexOf("trailer", i);
            }
            if (tr >= 0 && (p < 0 || tr < p)) {
                try {
                    Lexer lx = new Lexer(data, tr + 7);
                    Object d = lx.next();
                    if (d instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> m = (Map<String, Object>) d;
                        trailers.add(m);
                    }
                } catch (RuntimeException ignored) {
                    // 깨진 trailer — 무시
                }
                i = tr + 7;
                continue;
            }
            if (p < 0) {
                break;
            }
            Lexer lx = new Lexer(data, p);
            int num, gen;
            try {
                num = ((Number) lx.next()).intValue();
                gen = ((Number) lx.next()).intValue();
                lx.next(); // obj
                Object v = lx.next();
                if (lx.peekKeyword("stream") && v instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> dict = (Map<String, Object>) v;
                    int start = lx.afterStreamKeyword();
                    int end = streamEnd(dict, start);
                    byte[] raw = java.util.Arrays.copyOfRange(data, start, Math.max(start, end));
                    v = new Stream(dict, raw);
                    int es = indexOf("endstream", end);
                    i = es < 0 ? n : es + 9;
                } else {
                    i = Math.max(lx.pos, p + 1);
                }
                objects.put(num, v);
                gens.put(num, gen);
                if (v instanceof Stream s && "XRef".equals(name(s.dict.get("Type")))) {
                    trailers.add(s.dict);
                }
            } catch (RuntimeException ex) {
                i = p + 1;
            }
        }
        sawEof = indexOf("%%EOF", Math.max(0, n - 2048)) >= 0;
        if (!sawEof) {
            truncated = true;
            notes.add("파일 끝(%%EOF)이 없습니다 — 잘린 파일일 수 있어 읽힌 데까지만 넣었습니다");
        }
    }

    /** "N G obj" 시작 위치 (앞이 줄 시작·공백이어야 함). */
    private int findObjHeader(int from) {
        int i = from;
        while (true) {
            int o = indexOf("obj", i);
            if (o < 0) {
                return -1;
            }
            // 뒤: 구분자여야 함
            if (o + 3 < data.length && !isDelimOrWs(data[o + 3])) {
                i = o + 3;
                continue;
            }
            int j = o - 1;
            while (j >= 0 && isWs(data[j])) {
                j--;
            }
            int ge = j;
            while (j >= 0 && isDigit(data[j])) {
                j--;
            }
            if (ge == j) {
                i = o + 3;
                continue;
            }
            while (j >= 0 && isWs(data[j])) {
                j--;
            }
            int ne = j;
            while (j >= 0 && isDigit(data[j])) {
                j--;
            }
            if (ne == j || (j >= 0 && !isDelimOrWs(data[j]))) {
                i = o + 3;
                continue;
            }
            if (j + 1 < from) {
                i = o + 3;
                continue;
            }
            return j + 1;
        }
    }

    /** 스트림 끝 — /Length 가 맞으면 그대로, 아니면 endstream 을 찾는다. */
    private int streamEnd(Map<String, Object> dict, int start) {
        Object l = dict.get("Length");
        if (l instanceof Ref r) {
            Object v = objects.get(r.num());
            if (v == null) {   // 아직 못 읽은 객체 — 바로 찾아 읽기
                v = peekObject(r.num());
            }
            l = v;
        }
        if (l instanceof Number num) {
            int end = start + num.intValue();
            if (end <= data.length && end >= start) {
                int k = end;
                while (k < data.length && isWs(data[k])) {
                    k++;
                }
                if (startsWith(k, "endstream")) {
                    return end;
                }
            }
        }
        int es = indexOf("endstream", start);
        if (es < 0) {
            truncated = true;
            return data.length;
        }
        int end = es;
        if (end > start && data[end - 1] == '\n') {
            end--;
        }
        if (end > start && data[end - 1] == '\r') {
            end--;
        }
        return end;
    }

    /** 숫자 객체 하나를 미리 읽기 (Length 가 간접 참조일 때). */
    private Object peekObject(int num) {
        String key = num + " 0 obj";
        int p = indexOf(key, 0);
        while (p > 0 && !isDelimOrWs(data[p - 1])) {
            p = indexOf(key, p + 1);
        }
        if (p < 0) {
            return null;
        }
        try {
            Lexer lx = new Lexer(data, p);
            lx.next();
            lx.next();
            lx.next();
            return lx.next();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void expandObjectStreams() {
        List<Map.Entry<Integer, Object>> list = new ArrayList<>(objects.entrySet());
        for (var e : list) {
            if (!(e.getValue() instanceof Stream s) || !"ObjStm".equals(name(s.dict.get("Type")))) {
                continue;
            }
            try {
                byte[] d = decode(s);
                int count = num(s.dict.get("N"), 0);
                int first = num(s.dict.get("First"), 0);
                Lexer lx = new Lexer(d, 0);
                int[] nums = new int[count], offs = new int[count];
                for (int k = 0; k < count; k++) {
                    nums[k] = ((Number) lx.next()).intValue();
                    offs[k] = ((Number) lx.next()).intValue();
                }
                for (int k = 0; k < count; k++) {
                    Lexer ox = new Lexer(d, first + offs[k]);
                    Object v = ox.next();
                    objects.putIfAbsent(nums[k], v);   // 직접 쓰인 객체(나중 저장)가 우선
                }
            } catch (RuntimeException ex) {
                notes.add("객체 묶음 하나를 읽지 못했습니다");
            }
        }
    }

    // ------------------------------------------------------------------ 조회

    Object resolve(Object o) {
        int guard = 0;
        while (o instanceof Ref r && guard++ < 32) {
            o = objects.get(r.num());
        }
        return o;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> dict(Object o) {
        o = resolve(o);
        if (o instanceof Stream s) {
            return s.dict;
        }
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    List<Object> array(Object o) {
        o = resolve(o);
        if (o instanceof List<?> l) {
            @SuppressWarnings("unchecked")
            List<Object> x = (List<Object>) l;
            return x;
        }
        return o == null ? List.of() : List.of(o);
    }

    static String name(Object o) {
        return o instanceof Name n ? n.v() : null;
    }

    double number(Object o, double def) {
        o = resolve(o);
        return o instanceof Number n ? n.doubleValue() : def;
    }

    static int num(Object o, int def) {
        return o instanceof Number n ? n.intValue() : def;
    }

    /** 문서 맨 위 사전 (Catalog) — trailer /Root, 없으면 /Type /Catalog 객체. */
    Map<String, Object> catalog() {
        for (int i = trailers.size() - 1; i >= 0; i--) {
            Map<String, Object> c = dict(trailers.get(i).get("Root"));
            if (c != null) {
                return c;
            }
        }
        for (Object o : objects.values()) {
            Map<String, Object> d = o instanceof Map ? dict(o) : null;
            if (d != null && "Catalog".equals(name(d.get("Type")))) {
                return d;
            }
        }
        return null;
    }

    Map<String, Object> info() {
        for (int i = trailers.size() - 1; i >= 0; i--) {
            Map<String, Object> c = dict(trailers.get(i).get("Info"));
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ 필터

    byte[] decode(Stream s) {
        byte[] d = s.raw;
        List<Object> filters = array(s.dict.get("Filter"));
        List<Object> parms = array(s.dict.containsKey("DecodeParms") ? s.dict.get("DecodeParms") : s.dict.get("DP"));
        for (int i = 0; i < filters.size(); i++) {
            String f = name(resolve(filters.get(i)));
            Map<String, Object> p = i < parms.size() ? dict(parms.get(i)) : null;
            if (f == null) {
                continue;
            }
            d = switch (f) {
                case "FlateDecode", "Fl" -> predictor(inflate(d), p);
                case "LZWDecode", "LZW" -> predictor(lzw(d, p == null ? 1 : num(p.get("EarlyChange"), 1)), p);
                case "ASCIIHexDecode", "AHx" -> asciiHex(d);
                case "ASCII85Decode", "A85" -> ascii85(d);
                case "RunLengthDecode", "RL" -> runLength(d);
                default -> throw new IllegalStateException("이미지 필터 " + f);   // DCT·JPX·JBIG2·CCITT — 글자 아님
            };
        }
        return d;
    }

    /** 손상된 압축이면 풀린 데까지 돌려준다. */
    static byte[] inflate(byte[] d) {
        Inflater inf = new Inflater();
        inf.setInput(d);
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, d.length * 3));
        byte[] buf = new byte[16384];
        try {
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) {
                        break;
                    }
                }
                out.write(buf, 0, n);
                if (out.size() > 256L * 1024 * 1024) {
                    break;
                }
            }
        } catch (DataFormatException e) {
            // 헤더 없는 deflate 일 수 있음
            if (out.size() == 0) {
                Inflater raw = new Inflater(true);
                raw.setInput(d);
                try {
                    while (!raw.finished()) {
                        int n = raw.inflate(buf);
                        if (n == 0) {
                            break;
                        }
                        out.write(buf, 0, n);
                    }
                } catch (DataFormatException ignored) {
                    // 읽힌 데까지
                } finally {
                    raw.end();
                }
            }
        } finally {
            inf.end();
        }
        return out.toByteArray();
    }

    private byte[] predictor(byte[] d, Map<String, Object> p) {
        if (p == null) {
            return d;
        }
        int pred = num(resolve(p.get("Predictor")), 1);
        if (pred < 10) {
            return d;
        }
        int colors = num(resolve(p.get("Colors")), 1), bpc = num(resolve(p.get("BitsPerComponent")), 8), cols = num(resolve(p.get("Columns")), 1);
        int bpp = Math.max(1, colors * bpc / 8), row = (colors * bpc * cols + 7) / 8;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] prev = new byte[row];
        for (int i = 0; i + row < d.length + 1 && i < d.length; i += row + 1) {
            int t = d[i] & 0xFF;
            byte[] cur = new byte[row];
            for (int k = 0; k < row && i + 1 + k < d.length; k++) {
                int x = d[i + 1 + k] & 0xFF, a = k >= bpp ? cur[k - bpp] & 0xFF : 0, b = prev[k] & 0xFF, c = k >= bpp ? prev[k - bpp] & 0xFF : 0;
                int v = switch (t) {
                    case 1 -> x + a;
                    case 2 -> x + b;
                    case 3 -> x + (a + b) / 2;
                    case 4 -> {
                        int pp = a + b - c, pa = Math.abs(pp - a), pb = Math.abs(pp - b), pc = Math.abs(pp - c);
                        yield x + (pa <= pb && pa <= pc ? a : pb <= pc ? b : c);
                    }
                    default -> x;
                };
                cur[k] = (byte) v;
            }
            out.write(cur, 0, row);
            prev = cur;
        }
        return out.toByteArray();
    }

    static byte[] asciiHex(byte[] d) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int hi = -1;
        for (byte x : d) {
            if (x == '>') {
                break;
            }
            int v = Character.digit(x, 16);
            if (v < 0) {
                continue;
            }
            if (hi < 0) {
                hi = v;
            } else {
                out.write(hi * 16 + v);
                hi = -1;
            }
        }
        if (hi >= 0) {
            out.write(hi * 16);
        }
        return out.toByteArray();
    }

    static byte[] ascii85(byte[] d) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] g = new int[5];
        int n = 0;
        int i = 0;
        if (d.length > 1 && d[0] == '<' && d[1] == '~') {
            i = 2;
        }
        for (; i < d.length; i++) {
            int c = d[i] & 0xFF;
            if (c == '~') {
                break;
            }
            if (c == 'z' && n == 0) {
                out.write(0);
                out.write(0);
                out.write(0);
                out.write(0);
                continue;
            }
            if (c < '!' || c > 'u') {
                continue;
            }
            g[n++] = c - '!';
            if (n == 5) {
                long v = 0;
                for (int k = 0; k < 5; k++) {
                    v = v * 85 + g[k];
                }
                for (int k = 3; k >= 0; k--) {
                    out.write((int) (v >> (8 * k)) & 0xFF);
                }
                n = 0;
            }
        }
        if (n > 1) {
            for (int k = n; k < 5; k++) {
                g[k] = 84;
            }
            long v = 0;
            for (int k = 0; k < 5; k++) {
                v = v * 85 + g[k];
            }
            for (int k = 3; k >= 5 - n; k--) {
                out.write((int) (v >> (8 * k)) & 0xFF);
            }
        }
        return out.toByteArray();
    }

    static byte[] runLength(byte[] d) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i = 0;
        while (i < d.length) {
            int len = d[i++] & 0xFF;
            if (len == 128) {
                break;
            }
            if (len < 128) {
                for (int k = 0; k <= len && i < d.length; k++) {
                    out.write(d[i++]);
                }
            } else if (i < d.length) {
                byte b = d[i++];
                for (int k = 0; k < 257 - len; k++) {
                    out.write(b);
                }
            }
        }
        return out.toByteArray();
    }

    static byte[] lzw(byte[] d, int early) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<byte[]> table = new ArrayList<>();
        int codeLen = 9;
        long bits = 0;
        int nbits = 0;
        byte[] prev = null;
        int idx = 0;
        for (int k = 0; k < 256; k++) {
            table.add(new byte[] {(byte) k});
        }
        table.add(null);
        table.add(null);
        while (true) {
            while (nbits < codeLen && idx < d.length) {
                bits = (bits << 8) | (d[idx++] & 0xFF);
                nbits += 8;
            }
            if (nbits < codeLen) {
                break;
            }
            int code = (int) ((bits >> (nbits - codeLen)) & ((1 << codeLen) - 1));
            nbits -= codeLen;
            if (code == 256) {
                while (table.size() > 258) {
                    table.remove(table.size() - 1);
                }
                codeLen = 9;
                prev = null;
                continue;
            }
            if (code == 257) {
                break;
            }
            byte[] entry;
            if (code < table.size() && table.get(code) != null) {
                entry = table.get(code);
            } else if (prev != null) {
                entry = new byte[prev.length + 1];
                System.arraycopy(prev, 0, entry, 0, prev.length);
                entry[prev.length] = prev[0];
            } else {
                break;
            }
            out.write(entry, 0, entry.length);
            if (prev != null) {
                byte[] ne = new byte[prev.length + 1];
                System.arraycopy(prev, 0, ne, 0, prev.length);
                ne[prev.length] = entry[0];
                table.add(ne);
            }
            prev = entry;
            int sz = table.size() + early;
            if (sz >= 4096) {
                codeLen = 12;
            } else if (sz >= 2048) {
                codeLen = 12;
            } else if (sz >= 1024) {
                codeLen = 11;
            } else if (sz >= 512) {
                codeLen = 10;
            }
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------------ 바이트 도우미

    int indexOf(String s, int from) {
        return indexOf(data, s, from);
    }

    static int indexOf(byte[] d, String s, int from) {
        byte[] p = s.getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = Math.max(0, from); i <= d.length - p.length; i++) {
            for (int k = 0; k < p.length; k++) {
                if (d[i + k] != p[k]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private boolean startsWith(int at, String s) {
        if (at + s.length() > data.length) {
            return false;
        }
        for (int k = 0; k < s.length(); k++) {
            if (data[at + k] != s.charAt(k)) {
                return false;
            }
        }
        return true;
    }

    static boolean isWs(byte b) {
        return b == ' ' || b == '\n' || b == '\r' || b == '\t' || b == '\f' || b == 0;
    }

    static boolean isDelim(byte b) {
        return b == '(' || b == ')' || b == '<' || b == '>' || b == '[' || b == ']' || b == '{' || b == '}' || b == '/' || b == '%';
    }

    static boolean isDelimOrWs(byte b) {
        return isWs(b) || isDelim(b);
    }

    static boolean isDigit(byte b) {
        return b >= '0' && b <= '9';
    }

    // ================================================================== 어휘 분석기

    /** 객체·내용 스트림 공용. 간접 참조(N G R)는 숫자 두 개 뒤 R 을 보고 합친다. */
    static final class Lexer {
        final byte[] d;
        int pos;

        Lexer(byte[] d, int pos) {
            this.d = d;
            this.pos = pos;
        }

        boolean eof() {
            skipWs();
            return pos >= d.length;
        }

        void skipWs() {
            while (pos < d.length) {
                byte b = d[pos];
                if (isWs(b)) {
                    pos++;
                } else if (b == '%') {
                    while (pos < d.length && d[pos] != '\n' && d[pos] != '\r') {
                        pos++;
                    }
                } else {
                    break;
                }
            }
        }

        boolean peekKeyword(String k) {
            skipWs();
            for (int i = 0; i < k.length(); i++) {
                if (pos + i >= d.length || d[pos + i] != k.charAt(i)) {
                    return false;
                }
            }
            return true;
        }

        /** "stream" 다음 줄바꿈 뒤 데이터 시작 위치. */
        int afterStreamKeyword() {
            skipWs();
            pos += 6;
            if (pos < d.length && d[pos] == '\r') {
                pos++;
            }
            if (pos < d.length && d[pos] == '\n') {
                pos++;
            }
            return pos;
        }

        /** 다음 값. 끝이면 null 대신 예외. 내용 스트림에서는 연산자(Op)도 나온다. */
        Object next() {
            skipWs();
            if (pos >= d.length) {
                throw new IllegalStateException("eof");
            }
            byte b = d[pos];
            switch (b) {
                case '/':
                    return name();
                case '(':
                    return literal();
                case '[': {
                    pos++;
                    List<Object> l = new ArrayList<>();
                    while (true) {
                        skipWs();
                        if (pos >= d.length) {
                            return l;
                        }
                        if (d[pos] == ']') {
                            pos++;
                            return l;
                        }
                        Object v = next();
                        if (v instanceof Op op && op.v().equals("R") && l.size() >= 2) {
                            Object g = l.remove(l.size() - 1), n = l.remove(l.size() - 1);
                            l.add(new Ref(((Number) n).intValue(), ((Number) g).intValue()));
                        } else {
                            l.add(v);
                        }
                    }
                }
                case '<':
                    if (pos + 1 < d.length && d[pos + 1] == '<') {
                        pos += 2;
                        Map<String, Object> m = new LinkedHashMap<>();
                        while (true) {
                            skipWs();
                            if (pos >= d.length) {
                                return m;
                            }
                            if (d[pos] == '>' && pos + 1 < d.length && d[pos + 1] == '>') {
                                pos += 2;
                                return m;
                            }
                            Object k = next();
                            if (!(k instanceof Name kn)) {
                                continue;   // 잘못된 키 — 건너뜀
                            }
                            Object v = next();
                            if (v instanceof Number n1 && isRefAhead()) {
                                int save = pos;
                                Object g = next();
                                Object r = next();
                                if (g instanceof Number gn && r instanceof Op op && op.v().equals("R")) {
                                    v = new Ref(n1.intValue(), gn.intValue());
                                } else {
                                    pos = save;
                                }
                            }
                            m.put(kn.v(), v);
                        }
                    }
                    return hex();
                case ']':
                case '>':
                case ')':
                case '{':
                case '}':
                    pos++;
                    return new Op(String.valueOf((char) b));
                default:
                    break;
            }
            if (isDigit(b) || b == '-' || b == '+' || b == '.') {
                return number();
            }
            int s = pos;
            while (pos < d.length && !isDelimOrWs(d[pos])) {
                pos++;
            }
            String w = new String(d, s, pos - s, StandardCharsets.ISO_8859_1);
            return switch (w) {
                case "true" -> Boolean.TRUE;
                case "false" -> Boolean.FALSE;
                case "null" -> null;
                default -> new Op(w);
            };
        }

        /** 숫자 다음에 "숫자 R" 이 오는가. */
        private boolean isRefAhead() {
            int p = pos;
            while (p < d.length && isWs(d[p])) {
                p++;
            }
            int s = p;
            while (p < d.length && isDigit(d[p])) {
                p++;
            }
            if (p == s) {
                return false;
            }
            while (p < d.length && isWs(d[p])) {
                p++;
            }
            return p < d.length && d[p] == 'R' && (p + 1 >= d.length || isDelimOrWs(d[p + 1]));
        }

        private Object number() {
            int s = pos;
            pos++;
            while (pos < d.length && (isDigit(d[pos]) || d[pos] == '.' || d[pos] == '-')) {
                pos++;
            }
            String t = new String(d, s, pos - s, StandardCharsets.ISO_8859_1);
            try {
                if (t.indexOf('.') < 0) {
                    long v = Long.parseLong(t.replaceFirst("^\\+", "").replaceAll("(?<=.)-", ""));
                    return v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE ? (Object) (int) v : (Object) (double) v;
                }
                String c = t.replaceAll("(?<=.)-", "");
                if (c.equals("-") || c.equals(".") || c.equals("-.")) {
                    return 0;
                }
                return Double.parseDouble(c);
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        private Name name() {
            pos++;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            while (pos < d.length && !isDelimOrWs(d[pos])) {
                if (d[pos] == '#' && pos + 2 < d.length && Character.digit(d[pos + 1], 16) >= 0 && Character.digit(d[pos + 2], 16) >= 0) {
                    o.write(Character.digit(d[pos + 1], 16) * 16 + Character.digit(d[pos + 2], 16));
                    pos += 3;
                } else {
                    o.write(d[pos++]);
                }
            }
            byte[] nb = o.toByteArray();
            String s;
            try {
                s = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(nb)).toString();
            } catch (java.nio.charset.CharacterCodingException e) {
                s = new String(nb, StandardCharsets.ISO_8859_1);
            }
            return new Name(s);
        }

        private Str literal() {
            pos++;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            int depth = 1;
            while (pos < d.length) {
                byte b = d[pos++];
                if (b == '\\') {
                    if (pos >= d.length) {
                        break;
                    }
                    byte c = d[pos++];
                    switch (c) {
                        case 'n' -> o.write('\n');
                        case 'r' -> o.write('\r');
                        case 't' -> o.write('\t');
                        case 'b' -> o.write('\b');
                        case 'f' -> o.write('\f');
                        case '\r' -> {
                            if (pos < d.length && d[pos] == '\n') {
                                pos++;
                            }
                        }
                        case '\n' -> {
                        }
                        default -> {
                            if (c >= '0' && c <= '7') {
                                int v = c - '0';
                                for (int k = 0; k < 2 && pos < d.length && d[pos] >= '0' && d[pos] <= '7'; k++) {
                                    v = v * 8 + (d[pos++] - '0');
                                }
                                o.write(v & 0xFF);
                            } else {
                                o.write(c);
                            }
                        }
                    }
                } else if (b == '(') {
                    depth++;
                    o.write(b);
                } else if (b == ')') {
                    if (--depth == 0) {
                        break;
                    }
                    o.write(b);
                } else {
                    o.write(b);
                }
            }
            return new Str(o.toByteArray());
        }

        private Str hex() {
            pos++;
            int s = pos;
            while (pos < d.length && d[pos] != '>') {
                pos++;
            }
            byte[] h = asciiHex(java.util.Arrays.copyOfRange(d, s, pos));
            pos++;
            return new Str(h);
        }
    }
}
