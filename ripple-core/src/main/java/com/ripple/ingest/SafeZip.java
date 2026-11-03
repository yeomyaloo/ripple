package com.ripple.ingest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;

/**
 * 오피스·한글(HWPX) 파일 = zip. 압축 폭탄·외부 개체(XXE)를 막고 필요한 항목만 메모리로 읽는다.
 */
final class SafeZip {
    static final int MAX_ENTRIES = 5000;
    static final long MAX_ENTRY = 64L * 1024 * 1024;     // 항목 하나 풀었을 때 최대
    static final long MAX_TOTAL = 256L * 1024 * 1024;    // 전체 풀었을 때 최대

    private final Map<String, byte[]> entries = new LinkedHashMap<>();

    SafeZip(byte[] data) throws IOException {
        long total = 0;
        int count = 0;
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (++count > MAX_ENTRIES) {
                    throw new IOException("압축 안 파일이 너무 많습니다 (" + MAX_ENTRIES + "개 초과)");
                }
                if (e.isDirectory()) {
                    continue;
                }
                String name = e.getName().replace('\\', '/');
                if (!wanted(name)) {
                    continue;
                }
                byte[] b = readLimited(z, MAX_ENTRY);
                total += b.length;
                if (total > MAX_TOTAL) {
                    throw new IOException("압축을 풀면 너무 큽니다 (압축 폭탄 의심)");
                }
                entries.put(name, b);
            }
        }
    }

    /** 글을 뽑는 데 쓰는 항목만 (이미지·글꼴은 건너뜀). */
    private static boolean wanted(String n) {
        String l = n.toLowerCase();
        return l.endsWith(".xml") || l.endsWith(".rels") || l.endsWith(".hpf") || l.equals("mimetype") || l.endsWith("prvtext.txt");
    }

    private static byte[] readLimited(InputStream in, long max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        long n = 0;
        int r;
        while ((r = in.read(buf)) > 0) {
            n += r;
            if (n > max) {
                throw new IOException("압축 안 파일 하나가 너무 큽니다 (압축 폭탄 의심)");
            }
            out.write(buf, 0, r);
        }
        return out.toByteArray();
    }

    boolean has(String name) {
        return entries.containsKey(name);
    }

    byte[] bytes(String name) {
        return entries.get(name);
    }

    Iterable<String> names() {
        return entries.keySet();
    }

    Document xml(String name) {
        byte[] b = entries.get(name);
        return b == null ? null : parseXml(b);
    }

    static Document parseXml(byte[] b) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setExpandEntityReferences(false);
            DocumentBuilder db = f.newDocumentBuilder();
            db.setErrorHandler(null);
            return db.parse(new ByteArrayInputStream(b));
        } catch (Exception e) {
            throw new IllegalArgumentException("XML 을 읽지 못했습니다: " + e.getMessage(), e);
        }
    }
}
