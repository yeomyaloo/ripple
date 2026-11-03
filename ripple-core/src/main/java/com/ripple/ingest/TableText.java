package com.ripple.ingest;

import java.util.ArrayList;
import java.util.List;

/**
 * 표 → 검색하기 좋은 줄. 행마다 "머리글: 값 · 머리글: 값" 으로 펴서, 값만 떨어져 뜻을 잃지 않게 한다.
 * (예: "| 3 | 5 |" 대신 "단가(MD): 3 · 투입: 5")
 */
final class TableText {
    private TableText() {
    }

    /** 문서 속 표 (워드·한글·파워포인트) — 첫 행을 머리글로. */
    static void emit(List<List<String>> rows, String loc, Extracted out) {
        rows = trim(rows);
        if (rows.isEmpty()) {
            return;
        }
        int cols = rows.stream().mapToInt(List::size).max().orElse(0);
        if (cols <= 1) {
            for (List<String> r : rows) {
                out.add(r.isEmpty() ? "" : r.get(0), loc, Extracted.Kind.TEXT);
            }
            return;
        }
        if (rows.size() == 1) {
            out.add(String.join(" | ", nonEmpty(rows.get(0))), loc, Extracted.Kind.ROW);
            return;
        }
        List<String> head = rows.get(0);
        out.add(String.join(" | ", nonEmpty(head)), loc, Extracted.Kind.ROW);
        for (int i = 1; i < rows.size(); i++) {
            String line = pairs(head, rows.get(i));
            out.add(line, loc, Extracted.Kind.ROW);
        }
    }

    /**
     * 시트·CSV — 머리글 행을 찾는다 (값이 2칸 이상이고 가장 넓은 행의 절반 이상 차는 첫 행).
     * 머리글 위의 행(제목·설명)은 그냥 글로, 아래 행은 "[N행] 머리글: 값" 으로. rowNo = 원본 행 번호(1부터).
     */
    static void emitSheet(List<List<String>> rows, List<Integer> rowNo, String loc, Extracted out) {
        int maxFilled = 0;
        for (List<String> r : rows) {
            maxFilled = Math.max(maxFilled, nonEmpty(r).size());
        }
        int header = -1;
        for (int i = 0; i < rows.size(); i++) {
            int n = nonEmpty(rows.get(i)).size();
            if (n >= 2 && n * 2 >= maxFilled) {
                header = i;
                break;
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            List<String> r = rows.get(i);
            if (nonEmpty(r).isEmpty()) {
                continue;
            }
            if (header < 0 || i < header) {
                out.add(String.join(" ", nonEmpty(r)), loc, Extracted.Kind.TEXT);
            } else if (i == header) {
                out.add("[" + rowNo.get(i) + "행] " + String.join(" | ", nonEmpty(r)), loc, Extracted.Kind.ROW);
            } else {
                out.add("[" + rowNo.get(i) + "행] " + pairs(rows.get(header), r), loc, Extracted.Kind.ROW);
            }
        }
    }

    static String pairs(List<String> head, List<String> row) {
        List<String> parts = new ArrayList<>();
        for (int c = 0; c < row.size(); c++) {
            String v = clean(row.get(c));
            if (v.isEmpty()) {
                continue;
            }
            String h = c < head.size() ? clean(head.get(c)) : "";
            if (h.isEmpty()) {
                h = colName(c);
            }
            parts.add(h.equals(v) ? v : h + ": " + v);
        }
        return String.join(" · ", parts);
    }

    static String colName(int c) {
        StringBuilder sb = new StringBuilder();
        int n = c + 1;
        while (n > 0) {
            int m = (n - 1) % 26;
            sb.insert(0, (char) ('A' + m));
            n = (n - 1) / 26;
        }
        return sb.append("열").toString();
    }

    private static List<String> nonEmpty(List<String> r) {
        List<String> o = new ArrayList<>();
        for (String s : r) {
            if (!clean(s).isEmpty()) {
                o.add(clean(s));
            }
        }
        return o;
    }

    static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").strip();
    }

    private static List<List<String>> trim(List<List<String>> rows) {
        List<List<String>> o = new ArrayList<>();
        for (List<String> r : rows) {
            if (!nonEmpty(r).isEmpty()) {
                o.add(r);
            }
        }
        return o;
    }
}
