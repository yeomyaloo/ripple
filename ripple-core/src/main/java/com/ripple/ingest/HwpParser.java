package com.ripple.ingest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * 한글 97~2022 기본 형식(HWP 5.0) — 외부 라이브러리 없이 읽는다.
 * 파일은 OLE 복합 문서(여러 스트림을 담은 상자)이고, 본문은 BodyText/Section0, Section1 … 스트림에 압축돼 있다.
 * 문단 글(HWPTAG_PARA_TEXT)만 순서대로 뽑는다 — 표 칸 안 문단도 같은 순서로 나온다.
 * 암호 문서·배포용 문서는 본문이 암호화돼 있어 읽지 않고 안내한다.
 */
final class HwpParser {
    private static final int TAG_PARA_TEXT = 0x10 + 51;
    private static final int MAX_STREAM = 64 * 1024 * 1024;

    private HwpParser() {
    }

    static Extracted parse(byte[] data) throws IOException {
        Cfb cfb = new Cfb(data);
        byte[] header = cfb.stream("FileHeader");
        if (header == null || header.length < 40 || !new String(header, 0, 17, StandardCharsets.US_ASCII).equals("HWP Document File")) {
            return null;   // HWP 가 아닌 OLE 문서 (옛 워드·엑셀 등)
        }
        int props = ByteBuffer.wrap(header, 36, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        boolean compressed = (props & 1) != 0;
        if ((props & 2) != 0) {
            return Extracted.refused("hwp", Extracted.Status.ENCRYPTED, "암호가 걸린 한글 문서입니다. 한글에서 암호를 풀고 저장해 올려 주세요");
        }
        if ((props & 4) != 0) {
            return Extracted.refused("hwp", Extracted.Status.ENCRYPTED, "배포용 한글 문서라 본문이 잠겨 있습니다. 원본(배포용 아님)이나 PDF 로 올려 주세요");
        }
        Extracted out = new Extracted("hwp");
        String[] heading = {null};
        int sections = 0;
        for (int i = 0; ; i++) {
            byte[] raw = cfb.stream("BodyText/Section" + i);
            if (raw == null) {
                break;
            }
            sections++;
            byte[] body = compressed ? inflate(raw) : raw;
            section(body, out, heading);
        }
        if (sections == 0) {
            byte[] prv = cfb.stream("PrvText");
            if (prv == null) {
                throw new IOException("한글 문서 본문(BodyText)을 찾지 못했습니다");
            }
            out.warn("본문 대신 미리보기 글(첫 부분)만 읽었습니다");
            for (String l : new String(prv, StandardCharsets.UTF_16LE).split("\\R")) {
                out.add(l.replaceAll("[<>]", " ").strip(), "", Extracted.Kind.TEXT);
            }
        }
        out.pages = Math.max(1, sections);
        if (out.title == null && !out.lines.isEmpty()) {
            out.title = out.lines.get(0).text();
        }
        return out;
    }

    /** 레코드 헤더(태그 10비트·수준 10비트·크기 12비트, 크기 0xFFF 면 다음 4바이트) 를 따라가며 문단 글만. */
    private static void section(byte[] b, Extracted out, String[] heading) {
        ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        while (bb.remaining() >= 4) {
            int h = bb.getInt();
            int tag = h & 0x3FF;
            long size = (h >>> 20) & 0xFFF;
            if (size == 0xFFF) {
                if (bb.remaining() < 4) {
                    break;
                }
                size = bb.getInt() & 0xFFFFFFFFL;
            }
            if (size > bb.remaining()) {
                out.warn("본문 끝부분이 잘려 있어 읽은 데까지만 씁니다");
                break;
            }
            if (tag == TAG_PARA_TEXT) {
                String t = paraText(b, bb.position(), (int) size);
                if (!t.isEmpty()) {
                    if (t.length() <= 60 && t.matches("^(제\\s*\\d+\\s*[장절조]|\\d+\\.|[IVX]+\\.|[가-하]\\.)\\s.*")) {
                        out.heading(t, "'" + t + "'", 2);
                        heading[0] = t;
                    } else {
                        String loc = heading[0] == null ? "" : "'" + (heading[0].length() > 40 ? heading[0].substring(0, 40) + "…" : heading[0]) + "'";
                        out.add(t, loc, t.matches("^[-·•○□■◦※]\\s?.*") ? Extracted.Kind.LIST : Extracted.Kind.TEXT);
                    }
                }
            }
            bb.position(bb.position() + (int) size);
        }
    }

    /** UTF-16LE 글자. 0~31 은 조절 문자 — 1글자짜리(0·10·13·24~31)와 8글자짜리(나머지: 표·그림·각주 등 개체 자리)를 건너뛴다. */
    static String paraText(byte[] b, int off, int len) {
        StringBuilder sb = new StringBuilder();
        int end = off + len - 1;
        for (int i = off; i < end; ) {
            int c = (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8;
            if (c < 32) {
                if (c == 9) {
                    sb.append(' ');
                }
                boolean single = c == 0 || c == 10 || c == 13 || c >= 24;
                i += single ? 2 : 16;
                if (c == 10) {
                    sb.append(' ');
                }
                continue;
            }
            sb.append((char) c);
            i += 2;
        }
        return sb.toString().replace(' ', ' ').replaceAll("\\s+", " ").strip();
    }

    private static byte[] inflate(byte[] raw) throws IOException {
        Inflater inf = new Inflater(true);   // zlib 머리 없는 deflate
        inf.setInput(raw);
        ByteArrayOutputStream os = new ByteArrayOutputStream(raw.length * 4);
        byte[] buf = new byte[64 * 1024];
        try {
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) {
                        break;
                    }
                }
                os.write(buf, 0, n);
                if (os.size() > MAX_STREAM) {
                    throw new IOException("본문이 너무 큽니다");
                }
            }
        } catch (DataFormatException e) {
            throw new IOException("본문 압축을 풀지 못했습니다 (손상된 파일)");
        } finally {
            inf.end();
        }
        return os.toByteArray();
    }

    // ================================================================== OLE 복합 문서 (CFB) 읽기

    /** 섹터 체인(FAT)·작은 스트림(MiniFAT)·디렉터리만 읽는 최소 구현. 쓰기는 하지 않는다. */
    static final class Cfb {
        private static final int END = -2, FREE = -1;
        private final byte[] d;
        private final int sec;
        private final int[] fat;
        private final int[] miniFat;
        private final byte[] mini;
        private final int cutoff;
        private final Map<String, int[]> entries = new LinkedHashMap<>();   // 경로 → {시작 섹터, 크기}

        Cfb(byte[] d) throws IOException {
            this.d = d;
            if (d.length < 512) {
                throw new IOException("OLE 머리가 잘렸습니다");
            }
            ByteBuffer h = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            int shift = h.getShort(30) & 0xFFFF;
            if (shift != 9 && shift != 12) {
                throw new IOException("OLE 섹터 크기가 이상합니다");
            }
            sec = 1 << shift;
            int fatSectors = h.getInt(44);
            int dirStart = h.getInt(48);
            cutoff = h.getInt(56);
            int miniFatStart = h.getInt(60);
            int difatStart = h.getInt(68);
            int difatCount = h.getInt(72);
            if (fatSectors < 0 || fatSectors > d.length / sec + 1) {
                throw new IOException("OLE 할당표 크기가 이상합니다");
            }
            List<Integer> fatList = new ArrayList<>();
            for (int i = 0; i < 109 && fatList.size() < fatSectors; i++) {
                fatList.add(h.getInt(76 + i * 4));
            }
            int ds = difatStart;
            for (int k = 0; k < difatCount && ds >= 0 && fatList.size() < fatSectors; k++) {
                ByteBuffer s = sector(ds);
                int per = sec / 4 - 1;
                for (int i = 0; i < per && fatList.size() < fatSectors; i++) {
                    fatList.add(s.getInt(i * 4));
                }
                ds = s.getInt(per * 4);
            }
            fat = new int[fatList.size() * (sec / 4)];
            for (int i = 0; i < fatList.size(); i++) {
                ByteBuffer s = sector(fatList.get(i));
                for (int j = 0; j < sec / 4; j++) {
                    fat[i * (sec / 4) + j] = s.getInt(j * 4);
                }
            }
            byte[] dir = chain(dirStart, -1);
            ByteBuffer db = ByteBuffer.wrap(dir).order(ByteOrder.LITTLE_ENDIAN);
            int n = dir.length / 128;
            if (n == 0) {
                throw new IOException("OLE 목록이 비어 있습니다");
            }
            String[] names = new String[n];
            int[] type = new int[n], left = new int[n], right = new int[n], child = new int[n], start = new int[n];
            long[] size = new long[n];
            for (int i = 0; i < n; i++) {
                int o = i * 128;
                int nl = Math.min(db.getShort(o + 64) & 0xFFFF, 64);
                names[i] = nl >= 2 ? new String(dir, o, nl - 2, StandardCharsets.UTF_16LE) : "";
                type[i] = dir[o + 66];
                left[i] = db.getInt(o + 68);
                right[i] = db.getInt(o + 72);
                child[i] = db.getInt(o + 76);
                start[i] = db.getInt(o + 116);
                size[i] = db.getInt(o + 120) & 0xFFFFFFFFL;
            }
            // 루트(0)의 스트림 = 작은 스트림들을 담는 상자
            mini = type[0] == 5 && size[0] > 0 ? chain(start[0], size[0]) : new byte[0];
            byte[] mf = miniFatStart >= 0 ? chain(miniFatStart, -1) : new byte[0];
            ByteBuffer mb = ByteBuffer.wrap(mf).order(ByteOrder.LITTLE_ENDIAN);
            miniFat = new int[mf.length / 4];
            for (int i = 0; i < miniFat.length; i++) {
                miniFat[i] = mb.getInt(i * 4);
            }
            walk(child[0], "", names, type, left, right, child, start, size, new boolean[n], 0);
        }

        private void walk(int i, String prefix, String[] names, int[] type, int[] left, int[] right, int[] child, int[] start, long[] size,
                          boolean[] seen, int depth) {
            if (i < 0 || i >= names.length || seen[i] || depth > 64) {
                return;
            }
            seen[i] = true;
            walk(left[i], prefix, names, type, left, right, child, start, size, seen, depth + 1);
            String path = prefix + names[i];
            if (type[i] == 2) {
                entries.put(path, new int[] {start[i], (int) Math.min(size[i], Integer.MAX_VALUE)});
            } else if (type[i] == 1) {
                walk(child[i], path + "/", names, type, left, right, child, start, size, seen, depth + 1);
            }
            walk(right[i], prefix, names, type, left, right, child, start, size, seen, depth + 1);
        }

        /** 경로로 스트림 내용 (없으면 null). */
        byte[] stream(String path) throws IOException {
            int[] e = entries.get(path);
            if (e == null) {
                return null;
            }
            if (e[1] > MAX_STREAM) {
                throw new IOException("스트림이 너무 큽니다");
            }
            return e[1] < cutoff ? miniChain(e[0], e[1]) : chain(e[0], e[1]);
        }

        private ByteBuffer sector(int i) throws IOException {
            long off = (long) (i + 1) * sec;
            if (i < 0 || off + sec > d.length) {
                if (off < d.length) {   // 마지막 섹터가 덜 찬 파일
                    byte[] part = new byte[sec];
                    System.arraycopy(d, (int) off, part, 0, d.length - (int) off);
                    return ByteBuffer.wrap(part).order(ByteOrder.LITTLE_ENDIAN);
                }
                throw new IOException("OLE 섹터 위치가 파일 밖입니다");
            }
            return ByteBuffer.wrap(d, (int) off, sec).slice().order(ByteOrder.LITTLE_ENDIAN);
        }

        private byte[] chain(int s, long size) throws IOException {
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            int guard = 0;
            byte[] buf = new byte[sec];
            while (s != END && s != FREE && s >= 0) {
                if (s >= fat.length || ++guard > fat.length) {
                    throw new IOException("OLE 섹터 사슬이 끊겼습니다");
                }
                sector(s).get(buf);
                os.write(buf, 0, sec);
                if (size >= 0 && os.size() >= size) {
                    break;
                }
                s = fat[s];
            }
            byte[] all = os.toByteArray();
            if (size >= 0 && all.length > size) {
                byte[] cut = new byte[(int) size];
                System.arraycopy(all, 0, cut, 0, (int) size);
                return cut;
            }
            return all;
        }

        private byte[] miniChain(int s, int size) throws IOException {
            byte[] out = new byte[size];
            int pos = 0, guard = 0;
            while (pos < size && s >= 0) {
                if (s >= miniFat.length || ++guard > miniFat.length + 1) {
                    throw new IOException("OLE 작은 사슬이 끊겼습니다");
                }
                int off = s * 64;
                int n = Math.min(64, size - pos);
                if (off + n > mini.length) {
                    throw new IOException("OLE 작은 스트림 위치가 밖입니다");
                }
                System.arraycopy(mini, off, out, pos, n);
                pos += n;
                s = miniFat[s];
            }
            return out;
        }
    }
}
