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
 *   <li>줄이 꽉 차 다음 줄로 넘어간 문장을 한 줄로 잇는다. 어절(띄어쓰기) 단위로 줄을 바꾼 문서는 한 칸 띄워 잇되
 *       다음 줄이 조사·어미로 시작하면 붙이고, 글자 단위로 꽉 채운 문서는 한글-한글을 붙인다 (줄 끝 빈자리로 판단)</li>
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

    /** 이보다 많이 남기고 줄을 바꿨으면 글자 하나는 더 들어갈 자리였음 = 띄어쓰기 자리에서 바꾼 줄 (글자 크기 단위). */
    static final double ROOM_FOR_A_CHAR = 1.05;

    /**
     * 문서가 어절(띄어쓰기) 단위로 줄을 바꾸는가. 글자 단위로 꽉 채워 바꾸는 문서(워드 기본값·브라우저 등)는 넘어간 줄이
     * 거의 다 단 끝에 붙어 있고, 어절 단위 문서(한글 기본값 등)는 다음 어절이 안 들어가 끝이 들쭉날쭉하다.
     */
    static boolean wordWrapped(List<Extracted.Line> lines) {
        int wrapped = 0, roomy = 0;
        for (int i = 0; i + 1 < lines.size(); i++) {
            Extracted.Line l = lines.get(i);
            if (l.slack() >= 0 && continues(l, lines.get(i + 1))) {
                wrapped++;
                if (l.slack() > ROOM_FOR_A_CHAR) {
                    roomy++;
                }
            }
        }
        return wrapped >= 4 && roomy >= 0.25 * wrapped;
    }

    /**
     * cur 가 next 로 이어지는 줄인가 — 줄 끝 빈자리에 다음 줄 첫 어절이 들어갈 수 있었다면 거기서 문단이 끝난 것.
     * 빈자리를 모르는 형식(워드·한글 등)은 파서가 정한 wrapped 를 그대로 믿는다.
     */
    static boolean continues(Extracted.Line cur, Extracted.Line next) {
        if (!cur.wrapped() || !(joinable(next) || sentenceEnd(cur.text(), next.text()))) {
            return false;
        }
        return cur.slack() < 0 || cur.slack() < firstWordWidth(next.text()) + 0.35;
    }

    /** 첫 어절 폭 어림 (글자 크기 단위) — 한글·한자 1, 영문·숫자 0.55, 그 밖 0.35. */
    static double firstWordWidth(String s) {
        double w = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                break;
            }
            w += hangul(c) || Character.isIdeographic(c) ? 1.0 : Character.isLetterOrDigit(c) ? 0.55 : 0.35;
        }
        return w;
    }

    /** 줄 잇기. */
    private static void join(Extracted e) {
        boolean wordMode = wordWrapped(e.lines);
        List<Extracted.Line> out = new ArrayList<>();
        Extracted.Line cur = null;
        for (Extracted.Line l : e.lines) {
            if (cur != null && continues(cur, l)) {
                // 줄 하나만 보고 판단하지 않는다 — 브라우저는 마침표가 줄 첫머리에 오지 않게 앞 글자까지 넘겨서 빈자리가 생기기도 한다
                cur = cur.withText(glue(cur.text(), l.text(), wordMode), l.wrapped(), l.slack());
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

    /**
     * 단어 가운데서 줄이 바뀌었다고 볼 수 있는 다음 줄 시작 — 홀로 쓰이지 않는 조사·어미.
     * "…목적" + "으로 한다" → 붙임, "…것을" + "목적으로" → 띄움. 애매한 것(이·가·도·고)은 넣지 않는다 (띄우는 쪽이 읽기에 덜 해롭다).
     */
    private static final Pattern BOUND_START = Pattern.compile(
            "^(?:을|를|은|는|의|에서|에게|에|와|과|으로|로서|로써|로|께서|부터|까지|마다|처럼|보다|조차|밖에"
                    + "|이다|입니다|한다|합니다|했다|된다|됩니다|되며|하며|하고|하여|해서|하는|하지|하면|함|됨|임)(?=[\\s,.)·:;]|$)");

    /** 어절 끝에 주로 오는 글자 (조사·연결 어미). '의·이·가·도·서' 처럼 낱말 안에도 흔한 글자는 넣지 않는다. */
    private static final String WORD_END = "을를은는에와며면로께";

    static String glue(String a, String b) {
        return glue(a, b, false);
    }

    /**
     * 두 줄 잇기. atSpace = 띄어쓰기 자리에서 줄을 바꾼 것으로 보이는가 (어절 단위 문서이거나 줄 끝에 자리가 남음).
     * 글자 단위로 꽉 채운 문서는 단어 가운데서 끊기는 일이 많아 한글-한글을 붙인다 (검색 2글자 단위가 끊기지 않게).
     */
    static String glue(String a, String b, boolean atSpace) {
        if (a.isEmpty()) {
            return b;
        }
        char x = a.charAt(a.length() - 1), y = b.isEmpty() ? ' ' : b.charAt(0);
        if (x == '-' && a.length() >= 2 && Character.isLetter(a.charAt(a.length() - 2)) && Character.isLowerCase(y)) {
            return a.substring(0, a.length() - 1) + b;
        }
        if (hangul(x) && hangul(y)) {
            boolean bound = BOUND_START.matcher(b).lookingAt();
            // 글자 단위 문서라도 앞 줄이 조사·어미(을·를·은·는…)로 끝났으면 거기가 어절 끝일 가능성이 높다
            boolean space = !bound && (atSpace || WORD_END.indexOf(x) >= 0);
            return space ? a + " " + b : a + b;
        }
        return a + " " + b;
    }

    static boolean hangul(char c) {
        return c >= '가' && c <= '힣';
    }
}
