package com.ripple.ingest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * PDF 에서 뽑은 줄 다듬기 — 검색을 흐리는 것을 뺀다.
 * <ol>
 *   <li>쪽마다 위·아래에 되풀이되는 줄(머리말·꼬리말)과 쪽번호를 뺀다. 숫자는 #으로 바꿔 비교 ("3 / 10" = "4 / 10")</li>
 *   <li>줄이 꽉 차 다음 줄로 넘어간 문장을 한 줄로 잇는다. 한글-한글은 붙여서 (검색 2글자 단위가 끊기지 않게)</li>
 *   <li>영어 단어 끝 하이픈 줄바꿈("manage-/ment")을 잇는다</li>
 * </ol>
 */
final class TextCleaner {
    private TextCleaner() {
    }

    static final int EDGE = 4;   // 쪽 위·아래 몇 줄을 머리말·꼬리말 후보로 볼지

    private static final Pattern PAGE_NO = Pattern.compile(
            "^(?:[-–—\\s]*\\d{1,4}[-–—\\s]*|\\d{1,4}\\s*/\\s*\\d{1,4}|(?i:page|p\\.)\\s*\\d{1,4}(?:\\s*(?:of|/)\\s*\\d{1,4})?|\\d{1,4}\\s*(?:쪽|페이지|면)"
                    + "|[-–—]?\\s*\\d{1,4}\\s*/\\s*\\d{1,4}\\s*[-–—]?|\\(\\s*\\d{1,4}\\s*\\))$");
    private static final Pattern LIST_START = Pattern.compile(
            "^(?:[•○●□■▪◦▶▷※◆◇☐✓]\\s*|[-·*]\\s+|(?:\\d{1,3}[.)]|\\(\\d{1,3}\\)|[가-하][.)]|\\([가-하]\\)|제\\s*\\d+\\s*[조항장절]|[①-⑳]|[IVX]+\\.)\\s*)");

    static void clean(Extracted e) {
        removeRepeated(e);
        join(e);
    }

    static String norm(String s) {
        return s.replaceAll("\\d+", "#").replaceAll("\\s+", " ").strip();
    }

    /** 쪽 위·아래 끝 줄 중 여러 쪽에서 같은 자리(세로 위치)에 같은 글로 나오는 줄 = 머리말·꼬리말. */
    private static void removeRepeated(Extracted e) {
        java.util.Set<String> pageSet = new java.util.HashSet<>();
        Map<String, java.util.Set<String>> seenOn = new HashMap<>(), exactOn = new HashMap<>();
        for (Extracted.Line l : e.lines) {
            pageSet.add(l.loc());
            if (l.edge() != 0) {
                seenOn.computeIfAbsent(key(l), k -> new java.util.HashSet<>()).add(l.loc());
                exactOn.computeIfAbsent(l.text().strip() + "@" + Math.round(l.y() / 4), k -> new java.util.HashSet<>()).add(l.loc());
            }
        }
        int pages = pageSet.size();
        int need = pages >= 3 ? Math.max(2, (int) Math.ceil(pages * 0.5)) : pages == 2 ? 2 : Integer.MAX_VALUE;
        List<Extracted.Line> kept = new ArrayList<>();
        for (Extracted.Line l : e.lines) {
            boolean drop = false;
            if (l.edge() != 0) {
                String text = l.text().strip();
                // 본문과 떨어진 띠의 줄은 숫자만 다른 것도 같다고 보고, 본문에 붙은 줄은 글자까지 똑같고 거의 모든 쪽에 있을 때만
                boolean repeated = l.margin()
                        ? seenOn.getOrDefault(key(l), java.util.Set.of()).size() >= need && text.length() <= 160
                        : exactOn.getOrDefault(text + "@" + Math.round(l.y() / 4), java.util.Set.of()).size() >= Math.max(3, Math.ceil(pages * 0.8))
                                && text.length() <= 60;
                boolean pageNo = pages >= 2 && PAGE_NO.matcher(text).matches();
                drop = repeated || pageNo;
            }
            if (drop) {
                e.removedCount++;
                if (e.removed.size() < 8 && e.removed.stream().noneMatch(x -> norm(x).equals(norm(l.text())))) {
                    e.removed.add(l.text());
                }
            } else {
                kept.add(l);
            }
        }
        e.lines.clear();
        e.lines.addAll(kept);
    }

    /** 숫자를 지운 글 + 세로 위치(4pt 단위) — 2쪽짜리 문서에서는 "2/4" 같은 쪽번호도 같다고 본다. */
    private static String key(Extracted.Line l) {
        return norm(l.text()) + "@" + Math.round(l.y() / 4);
    }

    /** 줄 잇기. */
    private static void join(Extracted e) {
        List<Extracted.Line> out = new ArrayList<>();
        Extracted.Line cur = null;
        for (Extracted.Line l : e.lines) {
            if (cur != null && cur.wrapped() && (joinable(l) || sentenceEnd(cur.text(), l.text()))) {
                cur = cur.withText(glue(cur.text(), l.text()), l.wrapped());
                continue;
            }
            if (cur != null) {
                out.add(cur);
            }
            cur = l;
        }
        if (cur != null) {
            out.add(cur);
        }
        e.lines.clear();
        e.lines.addAll(out);
    }

    private static boolean joinable(Extracted.Line next) {
        if (next.kind() == Extracted.Kind.HEADING || next.kind() == Extracted.Kind.ROW) {
            return false;
        }
        return !LIST_START.matcher(next.text()).lookingAt();
    }

    /** "…보수한" + "다. ② …" — 한글 목록 기호(가. 나. 다.)처럼 보이지만 문장 끝이 줄바꿈된 것. */
    private static boolean sentenceEnd(String prev, String next) {
        return !prev.isEmpty() && hangul(prev.charAt(prev.length() - 1)) && next.matches("^[가-하][.)].*");
    }

    static String glue(String a, String b) {
        if (a.isEmpty()) {
            return b;
        }
        char x = a.charAt(a.length() - 1), y = b.isEmpty() ? ' ' : b.charAt(0);
        if (x == '-' && a.length() >= 2 && Character.isLetter(a.charAt(a.length() - 2)) && Character.isLowerCase(y)) {
            return a.substring(0, a.length() - 1) + b;
        }
        if (hangul(x) && hangul(y)) {
            return a + b;
        }
        return a + " " + b;
    }

    static boolean hangul(char c) {
        return c >= '가' && c <= '힣';
    }
}
