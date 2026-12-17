package com.ripple.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** 외부 라이브러리 없는 최소 xlsx 읽기 — 첫 시트의 셀 문자열(sharedStrings·inlineStr·숫자). */
public final class Xlsx {
    private Xlsx() {
    }

    public static List<List<String>> readFirstSheet(Path file) {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<String> shared = new ArrayList<>();
            ZipEntry ss = zip.getEntry("xl/sharedStrings.xml");
            if (ss != null) {
                Document d = parse(zip.getInputStream(ss));
                NodeList sis = d.getElementsByTagName("si");
                for (int i = 0; i < sis.getLength(); i++) {
                    shared.add(allText((Element) sis.item(i)));
                }
            }
            ZipEntry sheet = zip.getEntry("xl/worksheets/sheet1.xml");
            if (sheet == null) {
                throw new IllegalArgumentException("첫 시트를 찾을 수 없습니다: " + file);
            }
            Document d = parse(zip.getInputStream(sheet));
            List<List<String>> rows = new ArrayList<>();
            NodeList rowNodes = d.getElementsByTagName("row");
            int nextRow = 0;
            for (int r = 0; r < rowNodes.getLength(); r++) {
                Element row = (Element) rowNodes.item(r);
                // 행 번호(r)는 규격상 생략할 수 있다 — 없으면 앞 행 다음 줄 (일부 라이브러리가 만든 파일)
                String rowRef = row.getAttribute("r").trim();
                int rowIdx = rowRef.isEmpty() ? nextRow : Integer.parseInt(rowRef) - 1;
                nextRow = rowIdx + 1;
                while (rows.size() <= rowIdx) {
                    rows.add(new ArrayList<>());
                }
                List<String> cells = rows.get(rowIdx);
                NodeList cs = row.getElementsByTagName("c");
                int nextCol = 0;
                for (int c = 0; c < cs.getLength(); c++) {
                    Element cell = (Element) cs.item(c);
                    String cellRef = cell.getAttribute("r").trim();
                    int col = cellRef.isEmpty() ? nextCol : colIndex(cellRef);
                    nextCol = col + 1;
                    String t = cell.getAttribute("t");
                    String value;
                    if ("inlineStr".equals(t)) {
                        value = allText(cell);
                    } else {
                        NodeList v = cell.getElementsByTagName("v");
                        String raw = v.getLength() == 0 ? "" : v.item(0).getTextContent();
                        value = "s".equals(t) ? shared.get(Integer.parseInt(raw.trim())) : raw;
                    }
                    while (cells.size() <= col) {
                        cells.add("");
                    }
                    cells.set(col, value == null ? "" : value);
                }
            }
            return rows;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (Exception e) {
            throw new IllegalArgumentException("xlsx 읽기 실패: " + file + " — " + e.getMessage(), e);
        }
    }

    private static Document parse(InputStream in) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(false);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setExpandEntityReferences(false);
        DocumentBuilder b = f.newDocumentBuilder();
        try (InputStream is = in) {
            return b.parse(is);
        }
    }

    private static String allText(Element e) {
        NodeList ts = e.getElementsByTagName("t");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ts.getLength(); i++) {
            sb.append(ts.item(i).getTextContent());
        }
        return sb.toString();
    }

    static int colIndex(String ref) {
        int n = 0;
        for (char ch : ref.toCharArray()) {
            if (Character.isLetter(ch)) {
                n = n * 26 + (Character.toUpperCase(ch) - 'A' + 1);
            } else {
                break;
            }
        }
        return n - 1;
    }

    public static String cell(List<String> row, int i) {
        return row != null && i < row.size() && row.get(i) != null ? row.get(i).trim() : "";
    }
}
