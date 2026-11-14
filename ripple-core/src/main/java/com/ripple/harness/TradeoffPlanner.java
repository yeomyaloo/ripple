package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.index.ArtifactIndex;
import com.ripple.index.ArtifactIndex.BacklogItem;
import com.ripple.util.Json;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 정액 계약 맞교환 — 총액이 정해진 사업에서 변경·추가 요청이 오면, 돈을 더 받지 않고
 * 아직 만들지 않은 기능을 빼서(또는 다음 사업으로 미뤄서) 공수를 맞춘다.
 *
 * 규칙 (CON-PHASE2-2026 제9조):
 *   1) 대상: 우선순위가 '필수'가 아니고 진행 상태가 '미착수'인 기능
 *   2) 이번 요청과 같은 업무 영역(관련 요구사항 또는 분류가 겹침)은 뺀다 — 함께 바뀔 수 있음
 *   3) 우선순위 낮은 것부터, 같은 우선순위면 큰 것부터 담아 필요한 공수를 덮는다 (빼는 기능 수를 줄이려고)
 *   4) 다 담은 뒤 빼도 여전히 덮이는 기능은 도로 뺀다 (덜 삭감)
 * 같은 입력이면 같은 결과 — AI 를 쓰지 않는 계산이다. 확정은 양측 PM 이 한다.
 */
public final class TradeoffPlanner {
    static final String VERSION = "tradeoff-v1";
    private static final Map<String, Integer> RANK = Map.of("낮음", 0, "보통", 1, "높음", 2, "필수", 3);

    private final java.util.Collection<BacklogItem> backlog;
    private final Map<String, String> reqCategory;

    public TradeoffPlanner(ArtifactIndex index) {
        this(index.backlog.values(), categories(index));
    }

    /** 다른 사업의 기능 목록으로 계산할 때 (예: scenarios/ 의 정액 사업 시나리오). reqCategory: 요구사항 ID → 업무 영역. */
    public TradeoffPlanner(java.util.Collection<BacklogItem> backlog, Map<String, String> reqCategory) {
        this.backlog = backlog;
        this.reqCategory = reqCategory;
    }

    private static Map<String, String> categories(ArtifactIndex index) {
        Map<String, String> m = new java.util.HashMap<>();
        index.requirements.values().forEach(r -> m.put(r.id(), r.category()));
        return m;
    }

    /** 업무 영역을 직접 알려 줄 때 (요구사항 ID 없이) — 시나리오용. */
    public ObjectNode plan(String scope, List<String> touchedReq, Set<String> touchedCategories, JsonNode effort, boolean primary, String contractDoc) {
        return plan(scope, touchedReq, touchedCategories, effort, primary, contractDoc, false);
    }

    /**
     * @param scope      범위 판정 (IN_SCOPE · CHANGE · NEW)
     * @param touchedReq 이번 요청이 건드리는 요구사항 ID
     * @param effort     EffortCalculator 결과 (min·max)
     * @param primary    계약 방식이 정액(FIXED)이면 true — 화면 결론에 이 결과를 쓴다
     */
    public ObjectNode plan(String scope, List<String> touchedReq, JsonNode effort, boolean primary, String contractDoc) {
        return plan(scope, touchedReq, effort, primary, contractDoc, false);
    }

    /** infra: 인프라·보안 변경이면 앱 기능 맞교환 대상이 아니다 (운영 환경 작업은 기능 목록과 성격이 다름). */
    public ObjectNode plan(String scope, List<String> touchedReq, JsonNode effort, boolean primary, String contractDoc, boolean infra) {
        return plan(scope, touchedReq, Set.of(), effort, primary, contractDoc, infra);
    }

    private ObjectNode plan(String scope, List<String> touchedReq, Set<String> extraCats, JsonNode effort, boolean primary, String contractDoc,
                            boolean infra) {
        ObjectNode out = Json.obj();
        out.put("rule", VERSION);
        out.put("primary", primary);
        out.put("contractDoc", contractDoc == null ? "" : contractDoc);
        if (backlog.isEmpty()) {
            out.put("applicable", false);
            out.put("note", "2차 고도화 기능 목록이 없어 맞교환안을 만들지 않음");
            return out;
        }
        if (infra) {
            out.put("applicable", false);
            out.put("note", "인프라·보안 변경 — 앱 기능 맞교환 대상 아님 (운영 계약 범위에서 협의)");
            return out;
        }
        if (!"CHANGE".equals(scope) && !"NEW".equals(scope)) {
            out.put("applicable", false);
            out.put("note", "범위 내 요청 — 맞교환 필요 없음");
            return out;
        }
        out.put("applicable", true);
        double min = effort.path("min").asDouble();
        double max = effort.path("max").asDouble();
        double need = round((min + max) / 2);
        out.put("needMin", min);
        out.put("needMax", max);
        out.put("need", need);

        Set<String> touched = new LinkedHashSet<>(touchedReq);
        Set<String> touchedCats = new LinkedHashSet<>(extraCats);
        for (String r : touched) {
            String c = reqCategory.get(r);
            if (c != null) {
                touchedCats.add(c);
            }
        }
        List<BacklogItem> eligible = new ArrayList<>();
        ArrayNode excluded = out.putArray("excluded");
        for (BacklogItem b : backlog) {
            String why = null;
            if ("필수".equals(b.priority())) {
                why = "필수 기능 — 계약 핵심 과업";
            } else if ("완료".equals(b.status())) {
                why = "이미 완료";
            } else if (!"미착수".equals(b.status())) {
                why = "이미 " + b.status();
            } else if (b.requirements().stream().anyMatch(touched::contains)) {
                why = "이번 요청과 같은 요구사항(" + String.join(", ", b.requirements().stream().filter(touched::contains).toList()) + ")";
            } else if (touchedCats.contains(b.category())) {
                why = "이번 요청과 같은 업무 영역(" + b.category() + ")";
            }
            if (why != null) {
                ObjectNode x = item(b);
                x.put("reason", why);
                excluded.add(x);
            } else {
                eligible.add(b);
            }
        }
        eligible.sort(Comparator.comparingInt((BacklogItem b) -> RANK.getOrDefault(b.priority(), 1))
                .thenComparing(Comparator.comparingDouble(BacklogItem::md).reversed())
                .thenComparing(BacklogItem::id));
        ArrayNode cand = out.putArray("candidates");
        eligible.forEach(b -> cand.add(item(b)));

        // 담기: 낮은 우선순위·큰 기능부터 필요한 공수를 덮을 때까지
        List<BacklogItem> pick = new ArrayList<>();
        double sum = 0;
        for (BacklogItem b : eligible) {
            if (sum >= need) {
                break;
            }
            pick.add(b);
            sum += b.md();
        }
        // 덜 빼기: 우선순위 높은 것부터, 빼도 덮이면 도로 뺀다
        for (int i = pick.size() - 1; i >= 0; i--) {
            BacklogItem b = pick.get(i);
            if (sum - b.md() >= need) {
                pick.remove(i);
                sum -= b.md();
            }
        }
        sum = round(sum);
        ArrayNode plan = out.putArray("plan");
        pick.forEach(b -> plan.add(item(b)));
        out.put("planMd", sum);
        boolean covers = sum >= need;
        out.put("covers", covers);
        out.put("coversMax", sum >= max);
        out.put("shortfall", covers ? 0 : round(need - sum));
        out.put("headline", covers
                ? String.format("미착수 기능 %d개(%.1f MD)를 빼면 이번 요청 %.1f MD를 맞춥니다", pick.size(), sum, need)
                : String.format("빼도 되는 기능을 다 빼도 %.1f MD 모자람 — 범위 협의 필요", round(need - sum)));
        ArrayNode basis = out.putArray("basis");
        basis.add(String.format("필요 공수: 참고 범위 %.2f~%.2f MD 의 가운데 %.1f MD", min, max, need));
        basis.add("대상: 우선순위 '필수' 아님 + 진행 상태 '미착수' + 이번 요청과 다른 업무 영역 (" + (contractDoc == null ? "정액 계약" : contractDoc) + " 제9조)");
        basis.add("순서: 우선순위 낮은 것부터, 같으면 공수 큰 것부터 — 빼는 기능 수를 줄이고, 다 담은 뒤 빼도 되는 것은 도로 뺌");
        basis.add(sum >= max ? "참고 범위 최대치까지 덮음" : String.format("최대치 %.1f MD 까지는 %.1f MD 모자람 — 공수가 늘면 다음 후보로 조정", max, round(max - sum)));
        basis.add("같은 입력이면 같은 결과 (규칙 계산). 확정은 양측 PM 합의 — 과업 변경 확인서로 남김");
        return out;
    }

    private static ObjectNode item(BacklogItem b) {
        ObjectNode o = Json.obj();
        o.put("id", b.id());
        o.put("category", b.category());
        o.put("name", b.name());
        o.put("priority", b.priority());
        o.put("status", b.status());
        o.put("md", b.md());
        o.set("requirements", Json.valueToTree(b.requirements()));
        o.put("note", b.note());
        return o;
    }

    static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
