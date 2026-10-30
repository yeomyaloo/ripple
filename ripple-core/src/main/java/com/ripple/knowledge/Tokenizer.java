package com.ripple.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 검색용 토크나이저 — 외부 형태소 분석기 없이 한글·코드 혼합 문서를 다룬다.
 * <ul>
 *   <li>한글 연속 구간 → 2글자 단위(bigram). 1글자면 그대로. 조사가 붙어도 앞부분 bigram 이 맞는다 ("등급을" → 등급, 급을)</li>
 *   <li>영문·숫자·밑줄 → 소문자 토큰. camelCase·SNAKE_CASE 는 통째 + 조각 모두 (MemberGrade → membergrade, member, grade)</li>
 * </ul>
 * 같은 입력이면 항상 같은 토큰 (결정론).
 */
public final class Tokenizer {
    private Tokenizer() {
    }

    public static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        StringBuilder run = new StringBuilder();
        int kind = 0; // 1 = 한글, 2 = 영숫자
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ' ';
            int k = isHangul(c) ? 1 : (Character.isLetterOrDigit(c) || c == '_') ? 2 : 0;
            if (k != kind) {
                flush(run, kind, out);
                run.setLength(0);
                kind = k;
            }
            if (k != 0) {
                run.append(c);
            }
        }
        return out;
    }

    private static void flush(StringBuilder run, int kind, List<String> out) {
        if (run.length() == 0) {
            return;
        }
        String s = run.toString();
        if (kind == 1) {
            if (s.length() == 1) {
                out.add(s);
            } else {
                for (int i = 0; i + 2 <= s.length(); i++) {
                    out.add(s.substring(i, i + 2));
                }
            }
        } else if (kind == 2) {
            String whole = s.toLowerCase(Locale.ROOT);
            if (whole.length() >= 2 || Character.isDigit(whole.charAt(0))) {
                out.add(whole);
            }
            List<String> parts = splitIdentifier(s);
            if (parts.size() > 1) {
                for (String p : parts) {
                    if (p.length() >= 2) {
                        out.add(p);
                    }
                }
            }
        }
    }

    /** camelCase · snake_case 조각. */
    static List<String> splitIdentifier(String s) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '_') {
                if (cur.length() > 0) {
                    parts.add(cur.toString().toLowerCase(Locale.ROOT));
                }
                cur.setLength(0);
                continue;
            }
            boolean boundary = i > 0 && Character.isUpperCase(c) && Character.isLowerCase(s.charAt(i - 1));
            if (boundary && cur.length() > 0) {
                parts.add(cur.toString().toLowerCase(Locale.ROOT));
                cur.setLength(0);
            }
            cur.append(c);
        }
        if (cur.length() > 0) {
            parts.add(cur.toString().toLowerCase(Locale.ROOT));
        }
        return parts;
    }

    static boolean isHangul(char c) {
        return (c >= '가' && c <= '힣') || (c >= 'ㄱ' && c <= 'ㆎ');
    }
}
