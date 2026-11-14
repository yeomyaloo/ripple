package com.ripple.ingest;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 파일 하나 → 글 (형식 판별 → 형식별 파서 → 다듬기 → 품질 판정).
 * 형식은 확장자보다 파일 앞부분(시그니처)을 먼저 본다 — 이름만 .pdf 인 엑셀도 제대로 읽는다.
 */
public final class DocParser {
    public static final long MAX_BYTES = 50L * 1024 * 1024;

    private DocParser() {
    }

    /** 받는 형식 (화면 안내용). */
    public static final List<String> ACCEPTED = List.of("pdf", "docx", "xlsx", "pptx", "hwp", "hwpx", "csv", "txt", "md");

    public static Extracted parse(String fileName, byte[] data) {
        String ext = ext(fileName);
        String fmt = detect(data, ext);
        Extracted e;
        try {
            if (data.length > MAX_BYTES) {
                return Extracted.refused(ext, Extracted.Status.UNSUPPORTED, "파일이 너무 큽니다 (최대 " + (MAX_BYTES >> 20) + "MB). 나눠서 올려 주세요");
            }
            e = switch (fmt) {
                case "pdf" -> PdfParser.parse(data);
                case "docx" -> OfficeParser.docx(data);
                case "xlsx" -> OfficeParser.xlsx(data);
                case "pptx" -> OfficeParser.pptx(data);
                case "hwpx" -> OfficeParser.hwpx(data);
                case "csv", "tsv" -> csv(data, fmt);
                case "md", "txt" -> text(data, fmt);
                case "ole" -> ole(data, ext);
                case "zip-unknown" -> Extracted.refused(ext, Extracted.Status.UNSUPPORTED,
                        "압축 파일 안에서 워드·엑셀·파워포인트·한글 문서를 찾지 못했습니다");
                case "image" -> Extracted.refused(ext, Extracted.Status.NEEDS_OCR,
                        "사진·스캔 이미지입니다. 글자 인식(OCR)을 거쳐 PDF 로 저장하거나, 원문 파일을 올려 주세요");
                case "rtf" -> Extracted.refused(ext, Extracted.Status.UNSUPPORTED, "RTF 형식입니다. 워드에서 docx 또는 PDF 로 저장해 올려 주세요");
                case "html" -> Extracted.refused(ext, Extracted.Status.UNSUPPORTED, "웹 페이지(HTML)입니다. 브라우저에서 PDF 로 인쇄해 올려 주세요");
                default -> Extracted.refused(ext, Extracted.Status.UNSUPPORTED,
                        "읽을 수 없는 형식입니다. 받는 형식: " + String.join(", ", ACCEPTED));
            };
        } catch (Exception ex) {
            e = Extracted.refused(fmt, Extracted.Status.FAIL, "파일이 손상됐거나 형식이 맞지 않습니다 — " + ex.getMessage());
            return e;
        }
        String real = fmt.equals("ole") ? e.format : fmt;   // OLE 상자는 안을 열어 본 형식(hwp)으로 비교
        if (!real.equals(ext) && e.status.usable() && !ext.isEmpty() && !(real.equals("txt") && ext.equals("text"))) {
            e.warn("확장자는 ." + ext + " 이지만 실제 내용은 " + real + " 형식이라 " + real + " 로 읽었습니다");
        }
        if (e.status.usable()) {
            if (fmt.equals("pdf")) {
                TextCleaner.clean(e);
            }
            judge(e);
        }
        return e;
    }

    /** 읽은 결과의 상태 — 글자 수·깨짐 비율·이미지 쪽으로 판정. */
    static void judge(Extracted e) {
        int chars = e.chars();
        double broken = e.brokenRatio();
        if (e.status == Extracted.Status.ENCRYPTED || e.status == Extracted.Status.FAIL) {
            return;
        }
        if (chars < 20 && e.imageOnlyPages > 0) {
            e.status = Extracted.Status.NEEDS_OCR;
            e.statusDetail = "글자 없이 이미지로만 된 문서입니다 (스캔본). 글자 인식(OCR)을 거친 PDF 나 원문 파일을 올려 주세요";
            return;
        }
        if (chars == 0) {
            e.status = Extracted.Status.FAIL;
            e.statusDetail = "읽을 글이 없습니다";
            return;
        }
        if (broken > 0.30) {
            e.status = Extracted.Status.FAIL;
            e.statusDetail = String.format("글자의 %.0f%%가 깨져 읽을 수 없습니다 (글꼴 정보가 없는 PDF). 원문 파일이나 다른 방식으로 만든 PDF 를 올려 주세요", broken * 100);
            return;
        }
        List<String> why = new ArrayList<>();
        if (broken > 0.02) {
            why.add(String.format("깨진 글자 %.1f%%", broken * 100));
        }
        if (e.imageOnlyPages > 0) {
            why.add("이미지로만 된 쪽 " + e.imageOnlyPages + "개 (그 쪽 글은 빠짐)");
        }
        if (!why.isEmpty()) {
            e.status = Extracted.Status.WARN;
            e.statusDetail = String.join(" · ", why);
            why.forEach(e::warn);
        } else if (e.status == Extracted.Status.WARN && e.statusDetail == null) {
            e.statusDetail = String.join(" · ", e.warnings);
        }
        if (e.status == Extracted.Status.WARN && e.statusDetail == null) {
            e.statusDetail = String.join(" · ", e.warnings);
        }
    }

    // ================================================================== 형식 판별

    static String ext(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i + 1);
    }

    static String detect(byte[] b, String ext) {
        if (b.length >= 4 && (b[0] & 0xFF) == 0xD0 && (b[1] & 0xFF) == 0xCF && (b[2] & 0xFF) == 0x11 && (b[3] & 0xFF) == 0xE0) {
            return "ole";
        }
        String head = new String(b, 0, Math.min(b.length, 1024), StandardCharsets.ISO_8859_1);
        if (head.contains("%PDF-")) {
            return "pdf";
        }
        if (b.length >= 4 && b[0] == 'P' && b[1] == 'K' && (b[2] == 3 || b[2] == 5)) {
            String z = new String(b, 0, Math.min(b.length, 64 * 1024), StandardCharsets.ISO_8859_1);
            if (z.contains("word/")) {
                return "docx";
            }
            if (z.contains("xl/")) {
                return "xlsx";
            }
            if (z.contains("ppt/")) {
                return "pptx";
            }
            if (z.contains("application/hwp+zip") || z.contains("Contents/section") || z.contains("Contents/content.hpf")) {
                return "hwpx";
            }
            return List.of("docx", "xlsx", "pptx", "hwpx").contains(ext) ? ext : "zip-unknown";
        }
        if (head.startsWith("{\\rtf")) {
            return "rtf";
        }
        if (b.length >= 4 && ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                || (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 || head.startsWith("GIF8") || head.startsWith("II*") || head.startsWith("MM\0*"))) {
            return "image";
        }
        if (head.toLowerCase(Locale.ROOT).matches("(?s)\\s*(<!doctype html|<html).*")) {
            return "html";
        }
        if (looksBinary(b)) {
            return "binary";
        }
        return switch (ext) {
            case "csv", "tsv", "md" -> ext;
            case "markdown" -> "md";
            default -> "txt";
        };
    }

    private static boolean looksBinary(byte[] b) {
        int n = Math.min(b.length, 8192), zero = 0;
        boolean utf16 = b.length >= 2 && ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE || (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF);
        if (utf16) {
            return false;
        }
        for (int i = 0; i < n; i++) {
            if (b[i] == 0) {
                zero++;
            }
        }
        return zero > 0;
    }

    /** OLE 상자 — 한글(HWP 5.0)이면 읽고, 옛 워드·엑셀·파워포인트·암호 걸린 오피스면 안내. */
    private static Extracted ole(byte[] data, String ext) throws java.io.IOException {
        Extracted hwp;
        try {
            hwp = HwpParser.parse(data);
        } catch (java.io.IOException ex) {
            if (ext.equals("hwp")) {
                throw new java.io.IOException("한글 파일 구조를 읽지 못했습니다 (" + ex.getMessage() + ")");
            }
            hwp = null;
        }
        return hwp != null ? hwp : oldFormat(ext);
    }

    private static Extracted oldFormat(String ext) {
        String what = switch (ext) {
            case "hwp" -> "한글 문서가 아닌 OLE 파일입니다. 한글에서 다시 저장(HWP·HWPX)하거나 PDF 로 올려 주세요";
            case "doc" -> "워드 97-2003 형식(doc)입니다. 워드에서 docx 또는 PDF 로 저장해 올려 주세요";
            case "xls" -> "엑셀 97-2003 형식(xls)입니다. 엑셀에서 xlsx 로 저장해 올려 주세요";
            case "ppt" -> "파워포인트 97-2003 형식(ppt)입니다. pptx 또는 PDF 로 저장해 올려 주세요";
            case "docx", "xlsx", "pptx" -> "암호가 걸린 오피스 문서입니다. 암호를 풀고 저장해 올려 주세요";
            default -> "옛 오피스 형식입니다. PDF 나 새 형식(docx·xlsx·pptx)으로 저장해 올려 주세요";
        };
        Extracted.Status s = List.of("docx", "xlsx", "pptx").contains(ext) ? Extracted.Status.ENCRYPTED : Extracted.Status.UNSUPPORTED;
        return Extracted.refused(ext, s, what);
    }

    // ================================================================== 글자 파일

    private static Extracted text(byte[] data, String fmt) {
        TextDecode.Result r = TextDecode.decode(data);
        Extracted e = new Extracted(fmt);
        if (!r.charset().startsWith("UTF-8")) {
            e.warn("글자 인코딩 " + r.charset() + " 로 읽었습니다");
        }
        String section = null;
        boolean fence = false;
        String text = r.text();
        if (fmt.equals("md") && text.startsWith("---")) {     // 머리말이 있으면 떼어 냄
            int end = text.indexOf("\n---", 3);
            if (end > 0) {
                text = text.substring(text.indexOf('\n', end + 1) + 1);
            }
        }
        for (String raw : text.split("\\R")) {
            String l = raw.replace(' ', ' ').stripTrailing();
            if (fmt.equals("md")) {
                if (l.strip().startsWith("```")) {
                    fence = !fence;
                    continue;
                }
                var m = java.util.regex.Pattern.compile("^(#{1,6})\\s+(.*)$").matcher(l);
                if (!fence && m.find()) {
                    section = m.group(2).strip();
                    e.heading(section, "'" + section + "'", m.group(1).length());
                    if (e.title == null && m.group(1).length() == 1) {
                        e.title = section;
                    }
                    continue;
                }
                if (!fence && l.strip().matches("^\\|?\\s*:?-{3,}.*")) {   // 표 구분선
                    continue;
                }
            }
            Extracted.Kind k = l.strip().matches("^([-*+•·]|\\d+[.)])\\s+.*") ? Extracted.Kind.LIST : Extracted.Kind.TEXT;
            e.add(l, section == null ? "" : "'" + section + "'", k);
        }
        return e;
    }

    private static Extracted csv(byte[] data, String fmt) {
        TextDecode.Result r = TextDecode.decode(data);
        Extracted e = new Extracted("csv");
        if (!r.charset().startsWith("UTF-8")) {
            e.warn("글자 인코딩 " + r.charset() + " 로 읽었습니다");
        }
        String text = r.text();
        String first = text.lines().findFirst().orElse("");
        char sep = fmt.equals("tsv") ? '\t' : ',';
        int best = count(first, sep);
        for (char c : new char[] {'\t', ';', '|'}) {
            if (count(first, c) > best) {
                best = count(first, c);
                sep = c;
            }
        }
        List<List<String>> rows = new ArrayList<>();
        List<Integer> nums = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean q = false;
        int line = 1, rowStart = 1;
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : '\n';
            if (q) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        q = false;
                    }
                } else {
                    if (c == '\n') {
                        line++;
                    }
                    cell.append(c == '\n' || c == '\r' ? ' ' : c);
                }
            } else if (c == '"' && cell.toString().isBlank()) {
                q = true;
                cell.setLength(0);
            } else if (c == sep) {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n') {
                row.add(cell.toString());
                cell.setLength(0);
                if (!(row.size() == 1 && row.get(0).isBlank())) {
                    rows.add(row);
                    nums.add(rowStart);
                }
                row = new ArrayList<>();
                line++;
                rowStart = line;
            } else if (c != '\r') {
                cell.append(c);
            }
        }
        if (q) {
            e.warn("따옴표가 닫히지 않은 칸이 있습니다 (파일 끝까지 한 칸으로 읽음)");
        }
        e.pages = 1;
        TableText.emitSheet(rows, nums, "", e);
        return e;
    }

    private static int count(String s, char c) {
        int n = 0;
        boolean q = false;
        for (char x : s.toCharArray()) {
            if (x == '"') {
                q = !q;
            } else if (x == c && !q) {
                n++;
            }
        }
        return n;
    }
}
