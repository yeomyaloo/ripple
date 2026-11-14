package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.index.ArtifactIndex.BacklogItem;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 정액 사업 시나리오 — 변경요청을 들어온 순서대로 맞교환 계산에 넣는다.
 * 앞 요청에서 뺀 기능은 다음 요청의 후보에서 빠진다 (사업 전체로 보면 어떤 기능이 얼마나 빠지는지).
 * 입력: scenarios/<이름>/scenario.yaml (backlog · crs). AI 를 쓰지 않는 규칙 계산이라 다시 돌려도 같은 결과.
 */
public final class ScenarioRunner {

    public ObjectNode run(Path dir) {
        Map<String, Object> y = Yaml.read(dir.resolve("scenario.yaml"));
        Map<String, Object> contract = Yaml.map(y, "contract");
        Map<String, Object> pub = Yaml.map(contract, "public");
        Map<String, BacklogItem> backlog = new LinkedHashMap<>();
        for (Object o : Yaml.list(y, "backlog")) {
            BacklogItem b = new BacklogItem(Yaml.str(o, "id"), Yaml.str(o, "category"), Yaml.str(o, "name"), Yaml.str(o, "priority"),
                    Yaml.str(o, "status"), Yaml.num(o, "md", 0), Yaml.strings(o, "requirements"), Yaml.str(o, "note") == null ? "" : Yaml.str(o, "note"),
                    Yaml.strings(o, "dependsOn"));
            backlog.put(b.id(), b);
        }
        double backlogOpen = backlog.values().stream().filter(b -> "미착수".equals(b.status())).mapToDouble(BacklogItem::md).sum();

        ObjectNode out = Json.obj();
        out.put("name", Yaml.str(y, "name"));
        ObjectNode pc = out.putObject("public");
        for (String k : new String[] {"project", "contractor", "client", "period", "source"}) {
            pc.put(k, Yaml.str(pub, k));
        }
        pc.put("amountThousandWon", (long) Yaml.num(pub, "amountThousandWon", 0));
        out.put("rule", Yaml.str(contract, "rule"));
        ArrayNode areas = out.putArray("areas");
        for (Object a : Yaml.list(y, "areas")) {
            areas.add(Json.obj().put("name", Yaml.str(a, "name")).put("basis", Yaml.str(a, "basis")));
        }
        out.put("backlogItems", backlog.size());
        out.put("openMd", backlogOpen);

        ArrayNode steps = out.putArray("steps");
        Set<String> cutSoFar = new LinkedHashSet<>();
        double needTotal = 0;
        double cutTotal = 0;
        int uncovered = 0;
        for (Object c : Yaml.list(y, "crs")) {
            List<BacklogItem> remaining = new ArrayList<>();
            backlog.values().stream().filter(b -> !cutSoFar.contains(b.id())).forEach(remaining::add);
            double[] e = Yaml.range(c, "effort");
            ObjectNode effort = Json.obj().put("min", e[0]).put("max", e[1]);
            JsonNode t = new TradeoffPlanner(remaining, Map.of()).plan(Yaml.str(c, "scope"), List.of(),
                    new LinkedHashSet<>(Yaml.strings(c, "categories")), effort, true, "정액 계약 (가상 조항)");
            ObjectNode st = steps.addObject();
            st.put("id", Yaml.str(c, "id"));
            st.put("title", Yaml.str(c, "title"));
            st.put("scope", Yaml.str(c, "scope"));
            st.set("categories", Json.valueToTree(Yaml.strings(c, "categories")));
            st.set("result", t);
            if (t.path("applicable").asBoolean(false)) {
                needTotal += t.path("need").asDouble();
                cutTotal += t.path("planMd").asDouble();
                if (!t.path("covers").asBoolean()) {
                    uncovered++;
                }
                t.path("plan").forEach(x -> cutSoFar.add(x.path("id").asText()));
            }
        }
        ObjectNode sum = out.putObject("summary");
        sum.put("crs", steps.size());
        sum.put("needMd", TradeoffPlanner.round(needTotal));
        sum.put("cutMd", TradeoffPlanner.round(cutTotal));
        sum.put("cutFeatures", cutSoFar.size());
        sum.put("uncovered", uncovered);
        long mustTouched = cutSoFar.stream().filter(id -> "필수".equals(backlog.get(id).priority())).count();
        sum.put("mustCut", mustTouched);
        ArrayNode kept = sum.putArray("keptMust");
        backlog.values().stream().filter(b -> "필수".equals(b.priority())).forEach(b -> kept.add(b.name()));
        ArrayNode cut = sum.putArray("cut");
        cutSoFar.forEach(id -> {
            BacklogItem b = backlog.get(id);
            cut.add(Json.obj().put("id", id).put("name", b.name()).put("category", b.category()).put("priority", b.priority()).put("md", b.md()));
        });
        return out;
    }

    /** 결과를 사람이 읽는 분석서(md)로. */
    public static String markdown(JsonNode r) {
        StringBuilder md = new StringBuilder();
        JsonNode p = r.path("public");
        md.append("# ").append(r.path("name").asText()).append("\n\n");
        md.append("> 사업 규모(총액·기간)만 우리 그룹 공시 수주 실적 중 비슷한 규모를 참고한 **어림값**이고, 업종·사업명·발주처는 밝히지 않습니다. 업무 영역·기능 목록·변경요청·공수는 **가상**입니다.\n\n");
        md.append("| 항목 | 내용 |\n|---|---|\n");
        md.append("| 사업 | ").append(p.path("project").asText()).append(" |\n");
        md.append("| 수행사 · 발주처 | ").append(p.path("contractor").asText()).append(" · ").append(p.path("client").asText()).append(" |\n");
        md.append("| 기간 | ").append(p.path("period").asText()).append(" |\n");
        md.append(String.format("| 수주총액 | 약 %.0f억 원 (어림값) — 정액 |%n", p.path("amountThousandWon").asLong() / 100000.0));
        md.append("| 출처 | ").append(p.path("source").asText()).append(" |\n");
        md.append("| 조정 규칙 | ").append(r.path("rule").asText()).append(" |\n\n");
        if (r.path("areas").size() > 0) {
            md.append("## 업무 영역 (가상)\n\n| 영역 | 내용 |\n|---|---|\n");
            for (JsonNode a : r.path("areas")) {
                md.append("| ").append(a.path("name").asText()).append(" | ").append(a.path("basis").asText()).append(" |\n");
            }
            md.append('\n');
        }
        JsonNode s = r.path("summary");
        md.append("## 결과 요약\n\n");
        md.append(String.format("- 변경요청 %d건 · 필요 공수 합 %.1f MD → 추가 금액 없이 미착수 기능 %d개(%.1f MD)를 빼서 맞춤%n",
                s.path("crs").asInt(), s.path("needMd").asDouble(), s.path("cutFeatures").asInt(), s.path("cutMd").asDouble()));
        md.append(String.format("- 필수 기능은 하나도 빼지 않음 (빠진 필수 %d개) — 지킨 필수 기능: %s%n", s.path("mustCut").asInt(),
                String.join(", ", Json.strings(s, "keptMust"))));
        md.append(String.format("- 빼도 공수를 다 못 덮은 요청: %d건%n", s.path("uncovered").asInt()));
        md.append("- 규칙 계산이라 다시 돌려도 같은 결과 (AI 미사용)\n\n");
        md.append("## 요청별 조정안 (들어온 순서 — 앞에서 뺀 기능은 다음 요청 후보에서 제외)\n\n");
        md.append("| 요청 | 범위 | 필요 MD | 빼는 기능 | 뺀 MD | 결과 |\n|---|---|---|---|---|---|\n");
        for (JsonNode st : r.path("steps")) {
            JsonNode t = st.path("result");
            String scope = switch (st.path("scope").asText()) {
                case "NEW" -> "신규";
                case "CHANGE" -> "변경";
                default -> "범위 내";
            };
            if (!t.path("applicable").asBoolean(false)) {
                md.append("| ").append(st.path("id").asText()).append(' ').append(st.path("title").asText()).append(" | ").append(scope)
                        .append(" | — | — | — | ").append(t.path("note").asText()).append(" |\n");
                continue;
            }
            List<String> names = new ArrayList<>();
            t.path("plan").forEach(x -> names.add(x.path("name").asText() + "(" + x.path("priority").asText() + ")"
                    + (x.path("cascade").asText("").isEmpty() ? "" : " ← 선행 기능을 빼서 함께")));
            md.append("| ").append(st.path("id").asText()).append(' ').append(st.path("title").asText()).append(" | ").append(scope)
                    .append(String.format(" | %.1f | ", t.path("need").asDouble())).append(names.isEmpty() ? "—" : String.join(", ", names))
                    .append(String.format(" | %.1f | ", t.path("planMd").asDouble())).append(t.path("covers").asBoolean() ? "맞춤" : "모자람 — 범위 협의")
                    .append(" |\n");
        }
        md.append("\n## 빠진 기능 (사업 전체)\n\n| 기능 | 영역 | 우선순위 | MD |\n|---|---|---|---|\n");
        for (JsonNode c : s.path("cut")) {
            md.append("| ").append(c.path("id").asText()).append(' ').append(c.path("name").asText()).append(" | ").append(c.path("category").asText())
                    .append(" | ").append(c.path("priority").asText()).append(" | ").append(c.path("md").asDouble()).append(" |\n");
        }
        List<String> prereq = new ArrayList<>();
        for (JsonNode st : r.path("steps")) {
            for (JsonNode x : st.path("result").path("excluded")) {
                String why = x.path("reason").asText();
                String line = "| " + x.path("id").asText() + ' ' + x.path("name").asText() + " | " + why + " |";
                if (why.startsWith("선행 기능") && !prereq.contains(line)) {
                    prereq.add(line);
                }
            }
        }
        if (!prereq.isEmpty()) {
            md.append("\n## 선행 관계 때문에 빼지 않은 기능\n\n| 기능 | 이유 |\n|---|---|\n");
            prereq.forEach(l -> md.append(l).append('\n'));
        }
        md.append("\n## 확정까지 거칠 승인 절차 (조정안은 제안)\n\n");
        for (JsonNode st : r.path("steps")) {
            if (st.path("result").path("approval").size() > 0) {
                st.path("result").path("approval").forEach(a -> md.append("- ").append(a.asText()).append('\n'));
                break;
            }
        }
        md.append("\n<sub>같은 영역 제외: 요청이 건드리는 업무 영역(예: 지급·보안)의 기능은 함께 바뀔 수 있어 빼지 않는다. 선행 관계: 뺄 수 없는 기능이 기대는 기능은 빼지 않고, 선행 기능을 빼면 기대는 기능도 함께 뺀다. 필요 공수는 범위의 가운데 값.</sub>\n");
        return md.toString();
    }
}
