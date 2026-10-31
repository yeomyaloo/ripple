package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 위험도 — rules/risk-rules.yaml 의 요인(앱 8 + 인프라 5) 점수 합. LLM 이 아니라 규칙이 계산한다. */
public final class RiskCalculator {
    private final Map<String, Object> rules;

    public RiskCalculator(Map<String, Object> rules) {
        this.rules = rules;
    }

    public ObjectNode calculate(JsonNode intent, JsonNode trace, JsonNode candidates, JsonNode artifacts) {
        return calculate(intent, trace, candidates, artifacts, null);
    }

    /** infra: InfraAnalyzer 결과 (앱 CR 이면 null 이거나 isInfra=false → 인프라 요인 0점). */
    public ObjectNode calculate(JsonNode intent, JsonNode trace, JsonNode candidates, JsonNode artifacts, JsonNode infra) {
        boolean isInfra = infra != null && infra.path("isInfra").asBoolean(false);
        int existing = 0;
        int newCount = 0;
        int newTables = 0;
        int alterTables = 0;
        StringBuilder targets = new StringBuilder();
        for (JsonNode im : trace.path("impacts")) {
            boolean isNew = im.path("newItem").asBoolean(false);
            if (isNew) {
                newCount++;
            } else {
                existing++;
            }
            if ("TABLE".equals(Json.text(im, "kind"))) {
                if (isNew) {
                    newTables++;
                } else {
                    alterTables++;
                }
            }
            if (!isNew) {
                targets.append(' ').append(Json.text(im, "target"));
            }
        }
        String policy = Json.text(intent, "policyConstant");
        if (policy != null) {
            targets.append(' ').append(policy);
        }
        String hay = targets.toString().toLowerCase(Locale.ROOT);
        List<String> types = Json.strings(intent, "changeTypes");
        int enforcedSites = 0;
        if (candidates != null) {
            for (JsonNode c : candidates) {
                if (c.path("enforced").asBoolean()) {
                    enforcedSites++;
                }
            }
        }
        int artifactCount = artifacts == null ? 0
                : artifacts.path("requirements").size() + artifacts.path("screens").size() + artifacts.path("tcs").size();

        ArrayNode factors = Json.arr();
        int total = 0;
        for (Object f : Yaml.list(rules, "factors")) {
            String id = Yaml.str(f, "id");
            String name = Yaml.str(f, "name");
            int score = 0;
            String basis;
            switch (id) {
                case "IMPACT_BREADTH" -> {
                    int n = existing + newCount;
                    score = step(f, n);
                    basis = "영향 항목 " + n + "개 (기존 " + existing + " + 신규 " + newCount + ")";
                }
                case "MONEY_LOGIC" -> {
                    String hit = null;
                    for (String t : Yaml.strings(f, "tokens")) {
                        if (hay.contains(t)) {
                            hit = t;
                            break;
                        }
                    }
                    score = hit != null ? (int) Yaml.num(f, "score", 0) : 0;
                    basis = hit != null ? "금액 관련 대상 포함(" + hit + ")" : "금액 관련 대상 없음";
                }
                case "DB_STRUCTURE" -> {
                    if (newTables > 0) {
                        score = (int) Yaml.num(f, "newScore", 0);
                    } else if (alterTables > 0) {
                        score = (int) Yaml.num(f, "alterScore", 0);
                    }
                    basis = "테이블 신설 " + newTables + " / 변경 " + alterTables;
                }
                case "DATA_MIGRATION" -> {
                    boolean on = types.contains(Yaml.str(f, "changeType"));
                    score = on ? (int) Yaml.num(f, "score", 0) : 0;
                    basis = on ? "데이터 이관·재산정 포함" : "해당 없음";
                }
                case "CODE_SYNC" -> {
                    boolean on = types.contains(Yaml.str(f, "changeType")) && enforcedSites >= Yaml.num(f, "minSites", 4);
                    score = on ? (int) Yaml.num(f, "score", 0) : 0;
                    basis = types.contains(Yaml.str(f, "changeType")) ? "값 동기화 필수 위치 " + enforcedSites + "곳" : "해당 없음";
                }
                case "NEW_COMPONENT" -> {
                    score = step(f, newCount);
                    basis = "신규 구성요소 " + newCount + "개";
                }
                case "EXTERNAL" -> {
                    int n = intent.path("externalSystems").size();
                    score = n > 0 ? (int) Yaml.num(f, "score", 0) : 0;
                    basis = n > 0 ? "외부 연계 " + Json.strings(intent, "externalSystems") : "없음";
                }
                case "ARTIFACT_BURDEN" -> {
                    score = step(f, artifactCount);
                    basis = "수정 산출물 " + artifactCount + "건";
                }
                case "SECURITY_SEVERITY" -> {
                    String sev = Json.text(intent, "severity");
                    score = sev == null ? 0 : (int) Yaml.num(Yaml.map(f, "scores"), sev, 0);
                    basis = sev == null ? (types.contains("SECURITY_PATCH") ? "심각도 미기재 [확인 필요]" : "해당 없음") : "심각도 " + sev;
                }
                case "SERVICE_DOWNTIME" -> {
                    boolean on = isInfra && infra.path("downtime").path("required").asBoolean(false);
                    score = on ? (int) Yaml.num(f, "score", 0) : 0;
                    basis = !isInfra ? "해당 없음" : on ? infra.path("downtime").path("note").asText() : "운영 서비스 중단 없음 (이중화·전환·신규)";
                }
                case "PROD_FOOTPRINT" -> {
                    int n = isInfra ? infra.path("prodServers").asInt() : 0;
                    score = step(f, n);
                    basis = isInfra ? "운영 서버 " + n + "대 작업" : "해당 없음";
                }
                case "ROLLBACK_DIFFICULTY" -> {
                    boolean on = isInfra && infra.path("majorUpgrade").asBoolean(false);
                    score = on ? (int) Yaml.num(f, "score", 0) : 0;
                    basis = on ? "메이저 업그레이드 (" + String.join("·", Json.strings(infra, "componentTypes")) + ") — 원복 어려움" : isInfra ? "같은 버전 안 변경·설정" : "해당 없음";
                }
                case "APP_COUPLING" -> {
                    boolean on = isInfra && infra.path("appCoupled").asBoolean(false);
                    score = on ? (int) Yaml.num(f, "score", 0) : 0;
                    basis = on ? "앱 결합 구성요소 변경 — 앱 재빌드·회귀 시험" : isInfra ? "앱과 무관한 구성요소" : "해당 없음";
                }
                default -> basis = "알 수 없는 요인";
            }
            total += score;
            ObjectNode fo = Json.obj();
            fo.put("id", id);
            fo.put("name", name);
            fo.put("score", score);
            fo.put("basis", basis);
            factors.add(fo);
        }
        Map<String, Object> levels = Yaml.map(rules, "levels");
        String level = total >= ((Number) levels.get("HIGH")).intValue() ? "HIGH"
                : total >= ((Number) levels.get("MEDIUM")).intValue() ? "MEDIUM" : "LOW";
        ObjectNode out = Json.obj();
        out.put("level", level);
        out.put("score", total);
        out.set("factors", factors);
        return out;
    }

    private static int step(Object factor, int n) {
        for (Object s : Yaml.list(factor, "steps")) {
            if (n >= Yaml.num(s, "min", Double.MAX_VALUE)) {
                return (int) Yaml.num(s, "score", 0);
            }
        }
        return 0;
    }

    public static String label(String level) {
        return switch (level) {
            case "HIGH" -> "상";
            case "MEDIUM" -> "중";
            default -> "하";
        };
    }
}
