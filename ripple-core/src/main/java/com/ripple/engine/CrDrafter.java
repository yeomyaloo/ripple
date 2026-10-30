package com.ripple.engine;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Json;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;

/**
 * 자유 문장 → CR 요청서 초안. 양식을 모르는 사람이 "등급 하나 더 생길 건데 어디 바뀌는지 찾아줘" 라고만 해도 시작할 수 있게.
 * 하네스가 결정론으로 만든다(LLM 아님). 알 수 없는 칸은 지어내지 않고 [확인 필요] 로 두고 missingFields 에 적는다.
 */
public final class CrDrafter {
    public static final String BLANK = "[확인 필요]";
    static final int MIN_CONTENT = 10;

    private CrDrafter() {
    }

    /**
     * @param text   사용자가 쓴 문장 그대로
     * @param hints  아는 칸이 있으면 (title, department, requester, desiredDate, urgency, reason)
     * @param usedIds 이미 쓰는 CR 번호 — 초안 번호는 CR-901 부터 비어 있는 번호
     */
    public static ObjectNode draft(String text, Map<String, String> hints, LocalDate today, Set<String> usedIds) {
        String content = text == null ? "" : text.strip();
        if (content.length() < MIN_CONTENT) {
            throw new IllegalArgumentException("요청 내용이 너무 짧습니다(최소 " + MIN_CONTENT + "자). 무엇을 어떻게 바꾸고 싶은지 한두 문장으로 적어 주세요");
        }
        Map<String, String> h = hints == null ? Map.of() : hints;
        ObjectNode cr = Json.obj();
        ArrayNode missing = Json.arr();
        cr.put("crId", nextId(usedIds));
        cr.put("title", nz(h.get("title")) != null ? h.get("title").strip() : title(content));
        cr.put("requestDate", today.toString());
        cr.put("department", fill(h, "department", "요청 부서", missing));
        cr.put("requester", fill(h, "requester", "요청자", missing));
        cr.put("content", content);
        cr.put("reason", nz(h.get("reason")) == null ? "" : h.get("reason").strip());
        String desired = nz(h.get("desiredDate"));
        if (desired != null && desired.matches("\\d{4}-\\d{2}-\\d{2}")) {
            cr.put("desiredDate", desired);
        } else {
            cr.put("desiredDate", "");
            missing.add("희망 완료일");
        }
        String urgency = nz(h.get("urgency"));
        if (urgency != null && (urgency.equals("상") || urgency.equals("중") || urgency.equals("하"))) {
            cr.put("urgency", urgency);
        } else {
            cr.put("urgency", "중");
            missing.add("긴급도(기본값 '중'으로 둠)");
        }
        cr.put("attachments", "");
        cr.put("draft", true);
        cr.put("source", "자유 문장 접수 — 하네스가 요청서 초안으로 변환");
        cr.set("missingFields", missing);
        return cr;
    }

    /** 첫 문장(또는 첫 줄)을 40자 안으로. */
    static String title(String content) {
        String first = content.split("[\\r\\n]+")[0];
        int cut = -1;
        for (String end : new String[] {". ", "? ", "! ", "요. ", "다. "}) {
            int i = first.indexOf(end);
            if (i > 0 && (cut < 0 || i < cut)) {
                cut = i + end.strip().length();
            }
        }
        String t = (cut > 0 ? first.substring(0, cut) : first).strip();
        return t.length() > 40 ? t.substring(0, 39).strip() + "…" : t;
    }

    static String nextId(Set<String> used) {
        for (int n = 901; n <= 999; n++) {
            String id = String.format("CR-%03d", n);
            if (!used.contains(id)) {
                return id;
            }
        }
        throw new IllegalStateException("초안 CR 번호(CR-901~999)를 모두 썼습니다 — work/drafts 를 정리하세요");
    }

    private static String fill(Map<String, String> h, String key, String label, ArrayNode missing) {
        String v = nz(h.get(key));
        if (v != null) {
            return v.strip();
        }
        missing.add(label);
        return BLANK;
    }

    private static String nz(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
