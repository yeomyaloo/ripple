package com.ripple.ingest;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * PDF 암호 — "열기 암호 없이 인쇄·복사만 막은" 문서(빈 사용자 암호)는 표준 방식(RC4·AES-128·AES-256)으로 풀어 읽는다.
 * 열기 암호가 걸린 문서는 풀지 않는다 (ok = false → ENCRYPTED). 암호를 추측하거나 우회하지 않는다.
 */
final class PdfCrypt {
    private static final byte[] PAD = {
        (byte) 0x28, (byte) 0xBF, (byte) 0x4E, (byte) 0x5E, (byte) 0x4E, (byte) 0x75, (byte) 0x8A, (byte) 0x41,
        (byte) 0x64, (byte) 0x00, (byte) 0x4E, (byte) 0x56, (byte) 0xFF, (byte) 0xFA, (byte) 0x01, (byte) 0x08,
        (byte) 0x2E, (byte) 0x2E, (byte) 0x00, (byte) 0xB6, (byte) 0xD0, (byte) 0x68, (byte) 0x3E, (byte) 0x80,
        (byte) 0x2F, (byte) 0x0C, (byte) 0xA9, (byte) 0xFE, (byte) 0x64, (byte) 0x53, (byte) 0x69, (byte) 0x7A};

    Object encryptDict;
    Object encryptStreamSkip;
    boolean ok;
    String method = "";
    private byte[] fileKey;
    private int revision;
    private String strMethod = "RC4", stmMethod = "RC4";
    private boolean encryptMetadata = true;

    static PdfCrypt from(Pdf pdf) {
        Object enc = null;
        List<Object> id = List.of();
        for (int i = pdf.trailers.size() - 1; i >= 0; i--) {
            Map<String, Object> t = pdf.trailers.get(i);
            if (enc == null && t.get("Encrypt") != null) {
                enc = t.get("Encrypt");
            }
            if (id.isEmpty() && t.get("ID") != null) {
                id = pdf.array(t.get("ID"));
            }
        }
        if (enc == null) {
            return null;
        }
        PdfCrypt c = new PdfCrypt();
        Object resolved = pdf.resolve(enc);
        c.encryptDict = resolved;
        Map<String, Object> d = pdf.dict(enc);
        if (d == null) {
            return c;
        }
        try {
            c.init(pdf, d, id.isEmpty() || !(id.get(0) instanceof Pdf.Str s) ? new byte[0] : s.b);
        } catch (Exception e) {
            c.ok = false;
        }
        return c;
    }

    private void init(Pdf pdf, Map<String, Object> d, byte[] id0) throws Exception {
        if (!"Standard".equals(Pdf.name(d.get("Filter")))) {
            method = "인증서·외부 보안 처리기";
            return;
        }
        int v = Pdf.num(pdf.resolve(d.get("V")), 0);
        revision = Pdf.num(pdf.resolve(d.get("R")), 2);
        int lengthBits = Pdf.num(pdf.resolve(d.get("Length")), 40);
        byte[] o = bytes(pdf.resolve(d.get("O")));
        byte[] u = bytes(pdf.resolve(d.get("U")));
        Object pv = pdf.resolve(d.get("P"));
        int p = pv instanceof Number pn ? (int) pn.longValue() : 0;   // 부호 없는 32비트로 적은 파일도 있음
        Object em = pdf.resolve(d.get("EncryptMetadata"));
        encryptMetadata = !(em instanceof Boolean b) || b;
        if (v >= 4) {
            Map<String, Object> cf = pdf.dict(d.get("CF"));
            stmMethod = cfm(pdf, cf, Pdf.name(d.get("StmF")));
            strMethod = cfm(pdf, cf, Pdf.name(d.get("StrF")));
            if (cf != null) {
                for (Object x : cf.values()) {
                    Map<String, Object> f = pdf.dict(x);
                    if (f != null && f.get("Length") instanceof Number n) {
                        lengthBits = n.intValue() <= 32 ? n.intValue() * 8 : n.intValue();
                    }
                }
            }
        }
        if (revision >= 5) {
            byte[] ue = bytes(pdf.resolve(d.get("UE")));
            byte[] salt = Arrays.copyOfRange(u, 32, 40), ksalt = Arrays.copyOfRange(u, 40, 48);
            byte[] h = revision == 5 ? sha256(new byte[0], salt) : hash2b(new byte[0], salt, new byte[0]);
            if (!Arrays.equals(Arrays.copyOf(h, 32), Arrays.copyOf(u, 32))) {
                method = "AES-256 (열기 암호)";
                return;
            }
            byte[] ik = revision == 5 ? sha256(new byte[0], ksalt) : hash2b(new byte[0], ksalt, new byte[0]);
            Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Arrays.copyOf(ik, 32), "AES"), new IvParameterSpec(new byte[16]));
            fileKey = c.doFinal(Arrays.copyOf(ue, 32));
            stmMethod = "AESV3".equals(stmMethod) || "Identity".equals(stmMethod) ? stmMethod : "AESV3";
            strMethod = "AESV3".equals(strMethod) || "Identity".equals(strMethod) ? strMethod : "AESV3";
            method = "AES-256";
            ok = true;
            return;
        }
        int n = Math.max(5, Math.min(16, lengthBits / 8));
        if (revision == 2) {
            n = 5;
        }
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        md5.update(PAD);
        md5.update(Arrays.copyOf(o, 32));
        md5.update(new byte[] {(byte) p, (byte) (p >> 8), (byte) (p >> 16), (byte) (p >> 24)});
        md5.update(id0);
        if (revision >= 4 && !encryptMetadata) {
            md5.update(new byte[] {-1, -1, -1, -1});
        }
        byte[] key = md5.digest();
        if (revision >= 3) {
            for (int i = 0; i < 50; i++) {
                key = MessageDigest.getInstance("MD5").digest(Arrays.copyOf(key, n));
            }
        }
        key = Arrays.copyOf(key, n);
        boolean match;
        if (revision == 2) {
            match = Arrays.equals(rc4(key, PAD), Arrays.copyOf(u, 32));
        } else {
            MessageDigest m = MessageDigest.getInstance("MD5");
            m.update(PAD);
            m.update(id0);
            byte[] x = rc4(key, m.digest());
            for (int i = 1; i <= 19; i++) {
                byte[] k = new byte[key.length];
                for (int j = 0; j < k.length; j++) {
                    k[j] = (byte) (key[j] ^ i);
                }
                x = rc4(k, x);
            }
            match = Arrays.equals(Arrays.copyOf(x, 16), Arrays.copyOf(u, 16));
        }
        method = ("AESV2".equals(stmMethod) ? "AES-128" : "RC4-" + n * 8);
        if (!match) {
            method += " (열기 암호)";
            return;
        }
        fileKey = key;
        ok = true;
    }

    private static String cfm(Pdf pdf, Map<String, Object> cf, String filterName) {
        if (filterName == null || "Identity".equals(filterName)) {
            return "Identity";
        }
        Map<String, Object> f = cf == null ? null : pdf.dict(cf.get(filterName));
        String m = f == null ? null : Pdf.name(f.get("CFM"));
        if (m == null || "None".equals(m)) {
            return "Identity";
        }
        return m.equals("V2") ? "RC4" : m;
    }

    private static byte[] bytes(Object o) {
        return o instanceof Pdf.Str s ? s.b : new byte[0];
    }

    // ------------------------------------------------------------------ 객체 풀기

    void decryptObject(Object o, int num, int gen) {
        if (o instanceof Pdf.Str s) {
            s.b = decrypt(s.b, num, gen, strMethod);
        } else if (o instanceof List<?> l) {
            for (Object x : l) {
                decryptObject(x, num, gen);
            }
        } else if (o instanceof Map<?, ?> m) {
            for (Object x : m.values()) {
                decryptObject(x, num, gen);
            }
        } else if (o instanceof Pdf.Stream st) {
            String type = Pdf.name(st.dict.get("Type"));
            if ("XRef".equals(type) || (!encryptMetadata && "Metadata".equals(type))) {
                return;
            }
            for (Object x : st.dict.values()) {
                decryptObject(x, num, gen);
            }
            st.raw = decrypt(st.raw, num, gen, stmMethod);
        }
    }

    private byte[] decrypt(byte[] data, int num, int gen, String m) {
        try {
            if ("Identity".equals(m) || data.length == 0) {
                return data;
            }
            if ("AESV3".equals(m)) {
                return aes(fileKey, data);
            }
            byte[] k = new byte[fileKey.length + 5 + ("AESV2".equals(m) ? 4 : 0)];
            System.arraycopy(fileKey, 0, k, 0, fileKey.length);
            k[fileKey.length] = (byte) num;
            k[fileKey.length + 1] = (byte) (num >> 8);
            k[fileKey.length + 2] = (byte) (num >> 16);
            k[fileKey.length + 3] = (byte) gen;
            k[fileKey.length + 4] = (byte) (gen >> 8);
            if ("AESV2".equals(m)) {
                System.arraycopy(new byte[] {'s', 'A', 'l', 'T'}, 0, k, fileKey.length + 5, 4);
            }
            byte[] ok = Arrays.copyOf(MessageDigest.getInstance("MD5").digest(k), Math.min(fileKey.length + 5, 16));
            return "AESV2".equals(m) ? aes(ok, data) : rc4(ok, data);
        } catch (Exception e) {
            return data;
        }
    }

    private static byte[] aes(byte[] key, byte[] data) throws Exception {
        if (data.length < 32 || data.length % 16 != 0) {
            return data.length <= 16 ? new byte[0] : data;
        }
        Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(Arrays.copyOf(data, 16)));
        byte[] out = c.doFinal(data, 16, data.length - 16);
        int pad = out.length == 0 ? 0 : out[out.length - 1] & 0xFF;
        if (pad >= 1 && pad <= 16 && pad <= out.length) {
            boolean valid = true;
            for (int i = out.length - pad; i < out.length; i++) {
                valid &= (out[i] & 0xFF) == pad;
            }
            if (valid) {
                return Arrays.copyOf(out, out.length - pad);
            }
        }
        return out;
    }

    static byte[] rc4(byte[] key, byte[] data) {
        int[] s = new int[256];
        for (int i = 0; i < 256; i++) {
            s[i] = i;
        }
        for (int i = 0, j = 0; i < 256; i++) {
            j = (j + s[i] + (key[i % key.length] & 0xFF)) & 0xFF;
            int t = s[i];
            s[i] = s[j];
            s[j] = t;
        }
        byte[] out = new byte[data.length];
        for (int k = 0, i = 0, j = 0; k < data.length; k++) {
            i = (i + 1) & 0xFF;
            j = (j + s[i]) & 0xFF;
            int t = s[i];
            s[i] = s[j];
            s[j] = t;
            out[k] = (byte) (data[k] ^ s[(s[i] + s[j]) & 0xFF]);
        }
        return out;
    }

    private static byte[] sha256(byte[] a, byte[] b) throws Exception {
        MessageDigest m = MessageDigest.getInstance("SHA-256");
        m.update(a);
        m.update(b);
        return m.digest();
    }

    /** ISO 32000-2 알고리즘 2.B (R6). */
    private static byte[] hash2b(byte[] pwd, byte[] salt, byte[] udata) throws Exception {
        MessageDigest m = MessageDigest.getInstance("SHA-256");
        m.update(pwd);
        m.update(salt);
        m.update(udata);
        byte[] k = m.digest();
        int i = 0;
        while (true) {
            int unit = pwd.length + k.length + udata.length;
            byte[] k1 = new byte[unit * 64];
            for (int r = 0; r < 64; r++) {
                int off = r * unit;
                System.arraycopy(pwd, 0, k1, off, pwd.length);
                System.arraycopy(k, 0, k1, off + pwd.length, k.length);
                System.arraycopy(udata, 0, k1, off + pwd.length + k.length, udata.length);
            }
            Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(Arrays.copyOf(k, 16), "AES"), new IvParameterSpec(Arrays.copyOfRange(k, 16, 32)));
            byte[] e = c.doFinal(k1);
            int sum = 0;
            for (int j = 0; j < 16; j++) {
                sum += e[j] & 0xFF;
            }
            String alg = switch (sum % 3) {
                case 0 -> "SHA-256";
                case 1 -> "SHA-384";
                default -> "SHA-512";
            };
            k = MessageDigest.getInstance(alg).digest(e);
            i++;
            if (i >= 64 && (e[e.length - 1] & 0xFF) <= i - 32) {
                break;
            }
        }
        return Arrays.copyOf(k, 32);
    }
}
