package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.knowledge.KnowledgeDoc;
import com.ripple.knowledge.KnowledgeIndex;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 유사 과거 CR 실적 (EFFORT_BASIS 보조) — 하네스가 결정론으로 찾는다. LLM 이 고르지 않는다.
 * 참고 소요 계산식(EffortCalculator)은 바꾸지 않고, 옆에 실적 범위와 차이(gap)를 병기한다.
 * 근거 수준은 PRECEDENT — 코드 근거(L3·L2)가 아니라 과거 사례 참고.
 */
public final class PrecedentFinder {
    private final KnowledgeIndex knowledge;
    private final Map<String, Object> cfg;

    public PrecedentFinder(KnowledgeIndex knowledge, Map<String, Object> knowledgeSchema) {
        this.knowledge = knowledge;
        this.cfg = Yaml.map(knowledgeSchema, "precedent");
    }

    /** 검색 질의 = CR 제목 + 내용 + INTENT 키워드. */
    public static String query(JsonNode cr, JsonNode intent) {
        return String.join(" ", nz(Json.text(cr, "title")), nz(Json.text(cr, "content")), String.join(" ", Json.strings(intent, "keywords")));
    }

    public ObjectNode find(JsonNode cr, JsonNode intent, JsonNode effort) {
        List<KnowledgeIndex.Hit> hits = knowledge.precedents(query(cr, intent), Json.strings(intent, "changeTypes"));
        ArrayNode items = Json.arr();
        List<Double> mds = new ArrayList<>();
        for (KnowledgeIndex.Hit h : hits) {
            KnowledgeDoc d = h.doc();
            ObjectNode o = items.addObject();
            o.put("docId", d.id);
            o.put("title", d.title);
            o.put("score", h.score());
            o.put("level", "PRECEDENT");
            o.set("changeTypes", Json.valueToTree(d.strings("changeTypes")));
            Double md = d.number("actualMd");
            if (md == null) {
                o.putNull("actualMd");
            } else {
                o.put("actualMd", md);
                mds.add(md);
            }
            o.put("risk", String.valueOf(d.meta.getOrDefault("risk", "")));
            Object defects = d.meta.get("defectsAfter");
            if (defects instanceof Number n) {
                o.put("defectsAfter", n.intValue());
            } else {
                o.putNull("defectsAfter");
            }
            int mdLine = line(d, l -> l.contains("실제 투입"));
            o.put("evidence", mdLine > 0 ? d.path + ":" + mdLine : h.evidence());
            int retro = afterHeading(d, "회고");
            if (retro > 0) {
                o.put("lessonEvidence", d.path + ":" + retro);
                o.put("lesson", d.lines.get(retro - 1).replaceFirst("^[-*]\\s*", "").trim());
            }
        }
        ObjectNode out = Json.obj();
        out.set("items", items);
        out.put("n", items.size());
        if (mds.isEmpty()) {
            out.put("gap", "NONE");
            out.put("note", "유사 과거 CR 없음 — 실적 비교 불가 (단위값 기준 참고 범위만 사용)");
            return out;
        }
        Collections.sort(mds);
        double median = mds.size() % 2 == 1 ? mds.get(mds.size() / 2) : (mds.get(mds.size() / 2 - 1) + mds.get(mds.size() / 2)) / 2;
        out.put("min", mds.get(0));
        out.put("max", mds.get(mds.size() - 1));
        out.put("median", median);
        double lo = effort.path("min").asDouble() * Yaml.num(cfg, "gapWarnLow", 0.5);
        double hi = effort.path("max").asDouble() * Yaml.num(cfg, "gapWarnHigh", 1.5);
        String gap = median < lo ? "BELOW" : median > hi ? "ABOVE" : "WITHIN";
        out.put("gap", gap);
        out.put("note", switch (gap) {
            case "BELOW" -> String.format("유사 실적 중앙값 %.1f MD 가 참고 범위 %.2f~%.2f MD 보다 크게 작음 — 영향 범위 과대 또는 단위값 재검토",
                    median, effort.path("min").asDouble(), effort.path("max").asDouble());
            case "ABOVE" -> String.format("유사 실적 중앙값 %.1f MD 가 참고 범위 %.2f~%.2f MD 보다 크게 큼 — 영향 누락 또는 단위값 재검토",
                    median, effort.path("min").asDouble(), effort.path("max").asDouble());
            default -> String.format("유사 실적 %d건 %.1f~%.1f MD (중앙 %.1f) — 참고 범위와 같은 수준", mds.size(), mds.get(0),
                    mds.get(mds.size() - 1), median);
        });
        return out;
    }

    private static int line(KnowledgeDoc d, Predicate<String> p) {
        for (int i = d.bodyStartLine - 1; i < d.lines.size(); i++) {
            if (p.test(d.lines.get(i))) {
                return i + 1;
            }
        }
        return -1;
    }

    /** "## 제목" 아래 첫 내용 줄. */
    private static int afterHeading(KnowledgeDoc d, String heading) {
        int h = line(d, l -> l.startsWith("#") && l.contains(heading));
        if (h < 0) {
            return -1;
        }
        for (int i = h; i < d.lines.size(); i++) {
            String l = d.lines.get(i);
            if (l.startsWith("#")) {
                return -1;
            }
            if (!l.isBlank()) {
                return i + 1;
            }
        }
        return -1;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
