package com.ripple.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 개인정보 가리기 — AI 에게 넘기는 도구 결과에서 주민등록번호·이메일·전화번호·지정한 이름(고객사 등)을 가린다.
 * 설정은 project.yaml 의 privacy (mask: 켜기/끄기, names: 가릴 이름 목록). 화면·보고서·원본 파일은 바꾸지 않는다.
 * 인용 검사는 원문과 가린 원문을 둘 다 받아 주므로, AI 가 가린 글을 그대로 옮겨도 통과한다.
 */
public final class Masker {
    static final Pattern RRN = Pattern.compile("(?<!\\d)\\d{6}-[1-8]\\d{6}(?!\\d)");
    static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");
    static final Pattern MOBILE = Pattern.compile("(?<![\\d-])01[016789][- .]?\\d{3,4}[- .]?\\d{4}(?![\\d-])");
    static final Pattern PHONE = Pattern.compile("(?<![\\d-])0(2|[3-6][1-5]|70)-\\d{3,4}-\\d{4}(?![\\d-])");

    public static final String RRN_TAG = "[주민번호]";
    public static final String EMAIL_TAG = "[이메일]";
    public static final String PHONE_TAG = "[전화번호]";
    public static final String NAME_TAG = "[가린 이름]";

    public static final Masker OFF = new Masker(false, List.of());

    private final boolean on;
    private final List<String> names;

    public Masker(boolean on, List<String> names) {
        this.on = on;
        List<String> n = new ArrayList<>();
        for (String s : names) {
            if (s != null && !s.isBlank()) {
                n.add(s.strip());
            }
        }
        n.sort(Comparator.comparingInt(String::length).reversed());   // 긴 이름부터 — '가나다상사'가 '가나다'보다 먼저
        this.names = List.copyOf(n);
    }

    /** project.yaml 의 privacy 설정. 없으면 켜짐(패턴만). */
    public static Masker of(Map<String, Object> project) {
        Map<String, Object> p = Yaml.map(project, "privacy");
        boolean on = p == null || !Boolean.FALSE.equals(p.get("mask"));
        List<String> names = new ArrayList<>();
        if (p != null) {
            for (Object o : Yaml.list(p, "names")) {
                names.add(String.valueOf(o));
            }
        }
        return new Masker(on, names);
    }

    public boolean enabled() {
        return on;
    }

    /** 가린 글. 꺼져 있으면 그대로. */
    public String mask(String s) {
        return apply(s, null);
    }

    private String apply(String s, Map<String, Integer> count) {
        if (!on || s == null || s.isEmpty()) {
            return s;
        }
        String out = replace(RRN, s, RRN_TAG, count);
        out = replace(EMAIL, out, EMAIL_TAG, count);
        out = replace(MOBILE, out, PHONE_TAG, count);
        out = replace(PHONE, out, PHONE_TAG, count);
        for (String n : names) {
            int i = out.indexOf(n);
            while (i >= 0) {
                bump(count, NAME_TAG);
                out = out.substring(0, i) + NAME_TAG + out.substring(i + n.length());
                i = out.indexOf(n, i + NAME_TAG.length());
            }
        }
        return out;
    }

    private static String replace(Pattern p, String s, String tag, Map<String, Integer> count) {
        Matcher m = p.matcher(s);
        if (!m.find()) {
            return s;
        }
        StringBuilder sb = new StringBuilder();
        do {
            bump(count, tag);
            m.appendReplacement(sb, Matcher.quoteReplacement(tag));
        } while (m.find());
        m.appendTail(sb);
        return sb.toString();
    }

    private static void bump(Map<String, Integer> count, String tag) {
        if (count != null) {
            count.merge(tag, 1, Integer::sum);
        }
    }

    /**
     * 도구 결과 전체(JSON)의 글자를 가린다. 가린 것이 있으면 masked 칸에 종류별 개수를 붙인다 (AI 가 알고 가린 표시를 그대로 쓰게).
     */
    public JsonNode mask(JsonNode node) {
        if (!on || node == null) {
            return node;
        }
        Map<String, Integer> count = new LinkedHashMap<>();
        JsonNode out = walk(node.deepCopy(), count);
        if (!count.isEmpty() && out instanceof ObjectNode o) {
            ObjectNode m = o.putObject("masked");
            count.forEach(m::put);
            o.put("maskedNote", "개인정보를 가렸습니다. 인용할 때는 가린 표시를 그대로 옮기세요.");
        }
        return out;
    }

    private JsonNode walk(JsonNode n, Map<String, Integer> count) {
        if (n.isTextual()) {
            String m = apply(n.asText(), count);
            return m.equals(n.asText()) ? n : TextNode.valueOf(m);
        }
        if (n instanceof ObjectNode o) {
            Iterator<Map.Entry<String, JsonNode>> it = o.fields();
            List<Map.Entry<String, JsonNode>> fields = new ArrayList<>();
            it.forEachRemaining(fields::add);
            for (Map.Entry<String, JsonNode> e : fields) {
                o.set(e.getKey(), walk(e.getValue(), count));
            }
            return o;
        }
        if (n instanceof ArrayNode a) {
            for (int i = 0; i < a.size(); i++) {
                a.set(i, walk(a.get(i), count));
            }
            return a;
        }
        return n;
    }
}
