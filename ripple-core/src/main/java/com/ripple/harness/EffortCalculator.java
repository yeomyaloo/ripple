package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.util.List;
import java.util.Map;

/**
 * 추가 소요 참고 범위 — Σ(영향 항목 × 단위 MD) + 산출물 수정 + 회귀 테스트 → 관리·버퍼.
 * 총액은 사람이 확정한다: 단가·금액은 계산하지 않고 비워 둔다.
 */
public final class EffortCalculator {
    private final Map<String, Object> ref;
    private final Map<String, Object> rateCard;

    public EffortCalculator(Map<String, Object> ref, Map<String, Object> rateCard) {
        this.ref = ref;
        this.rateCard = rateCard;
    }

    public ObjectNode calculate(JsonNode intent, JsonNode trace, JsonNode artifacts) {
        return calculate(intent, trace, artifacts, null);
    }

    /** infra: InfraAnalyzer 결과 — 인프라 영향은 서버별 작업 단위·검증·리허설·작업 문서로 따로 센다. */
    public ObjectNode calculate(JsonNode intent, JsonNode trace, JsonNode artifacts, JsonNode infra) {
        boolean isInfra = infra != null && infra.path("isInfra").asBoolean(false);
        Map<String, Object> iref = Yaml.map(ref, "infra");
        ArrayNode lines = Json.arr();
        double min = 0;
        double max = 0;
        double prdMin = 0;
        double prdMax = 0;
        Map<String, Object> units = Yaml.map(ref, "units");
        Map<String, JsonNode> serverInfo = new java.util.HashMap<>();
        if (isInfra) {
            infra.path("servers").forEach(x -> serverInfo.put(x.path("id").asText(), x));
        }
        for (JsonNode im : trace.path("impacts")) {
            boolean isNew = im.path("newItem").asBoolean(false);
            String kind = Json.text(im, "kind");
            double[] r;
            String type = isNew ? "신규" : "수정";
            if ("SERVER".equals(kind)) {
                JsonNode si = serverInfo.get(Json.text(im, "target"));
                String action = si == null ? (isNew ? "NEW" : "CONFIG") : si.path("action").asText("CONFIG");
                r = Yaml.range(Yaml.map(iref, "server"), action);
                type = com.ripple.infra.InfraAnalyzer.natureLabel(action);
                if (si != null && "PRD".equals(si.path("env").asText())) {
                    prdMin += r[0];
                    prdMax += r[1];
                }
            } else if ("COMPONENT".equals(kind)) {
                r = Yaml.range(Yaml.map(iref, "component"), isNew ? "new" : "change");
                type = isNew ? "신규" : "준비·호환성";
            } else if ("NETWORK".equals(kind)) {
                r = Yaml.range(Yaml.map(iref, "network"), isNew ? "new" : "change");
            } else {
                r = Yaml.range(Yaml.map(units, kind), isNew ? "new" : "change");
            }
            min += r[0];
            max += r[1];
            ObjectNode l = Json.obj();
            l.put("item", kind + " " + Json.text(im, "target"));
            l.put("type", type);
            l.put("min", r[0]);
            l.put("max", r[1]);
            lines.add(l);
        }
        Map<String, Object> art = Yaml.map(ref, "artifacts");
        min += addArtifact(lines, "요구사항 정의서 수정", artifacts.path("requirements").size(), Yaml.range(art, "requirement"));
        max += lastMax(lines);
        min += addArtifact(lines, "화면설계서 수정", artifacts.path("screens").size(), Yaml.range(art, "screenDesign"));
        max += lastMax(lines);
        min += addArtifact(lines, "테스트케이스 수정·수행", artifacts.path("tcs").size(), Yaml.range(art, "testcase"));
        max += lastMax(lines);
        min += addArtifact(lines, "회귀 테스트", artifacts.path("regressionTcs").size(), Yaml.range(ref, "regressionPerTc"));
        max += lastMax(lines);
        Map<String, Object> lref = Yaml.map(ref, "links");
        if (!lref.isEmpty()) {
            for (JsonNode f : artifacts.path("interfaces")) {
                min += addFixed(lines, "연계 시험 " + f.path("id").asText() + " " + f.path("name").asText() + " (상대: " + f.path("partner").asText() + ")",
                        Yaml.range(lref, "interface"), "연계");
                max += lastMax(lines);
            }
            for (JsonNode b : artifacts.path("batchJobs")) {
                min += addFixed(lines, "배치 회귀 " + b.path("id").asText() + " " + b.path("name").asText(), Yaml.range(lref, "batch"), "배치");
                max += lastMax(lines);
            }
        }
        if (isInfra) {
            if (infra.path("stagingTouched").asBoolean(false)) {
                min += addFixed(lines, "검증 환경 적용 확인", Yaml.range(iref, "stagingVerify"));
                max += lastMax(lines);
            }
            if (infra.path("appCoupled").asBoolean(false)) {
                min += addFixed(lines, "앱 재빌드·전체 화면 스모크·회귀 (앱 결합 구성요소)", Yaml.range(iref, "appRegression"));
                max += lastMax(lines);
            }
            if (infra.path("dbUpgrade").asBoolean(false)) {
                min += addFixed(lines, "DB 백업·사본 리허설", Yaml.range(iref, "rehearsal"));
                max += lastMax(lines);
            }
            min += addFixed(lines, "작업계획서·되돌리기 계획·위원회 자료", Yaml.range(iref, "workPlan"));
            max += lastMax(lines);
            min += addFixed(lines, "작업 결과 보고·구성 목록 갱신", Yaml.range(iref, "closeOut"));
            max += lastMax(lines);
        }
        double[] buf = Yaml.range(ref, "managementBuffer");
        double subMin = min;
        double subMax = max;
        min = round(min * (1 + buf[0]));
        max = round(max * (1 + buf[1]));
        ObjectNode out = Json.obj();
        out.set("lines", lines);
        out.put("subtotalMin", round(subMin));
        out.put("subtotalMax", round(subMax));
        out.put("bufferMin", buf[0]);
        out.put("bufferMax", buf[1]);
        out.put("min", min);
        out.put("max", max);
        ArrayNode roles = Json.arr();
        List<Object> roleDefs = isInfra ? infraRoles(iref, infra.path("appCoupled").asBoolean(false) || infra.path("withApp").asBoolean(false))
                : Yaml.list(ref, "roles");
        for (Object r : roleDefs) {
            double share = Yaml.num(r, "share", 0);
            ObjectNode ro = Json.obj();
            ro.put("id", Yaml.str(r, "id"));
            ro.put("name", Yaml.str(r, "name"));
            ro.put("share", share);
            ro.put("min", round(min * share));
            ro.put("max", round(max * share));
            ro.putNull("unitPricePerMd");
            for (Object rc : Yaml.list(rateCard, "roles")) {
                if (Yaml.str(rc, "id").equals(Yaml.str(r, "id")) && Yaml.str(rc, "unitPricePerMd") != null) {
                    ro.put("unitPricePerMd", Yaml.str(rc, "unitPricePerMd"));
                }
            }
            roles.add(ro);
        }
        out.set("roles", roles);
        if (isInfra) {
            out.set("externalCosts", infra.path("externalCosts").deepCopy());
            ObjectNode off = out.putObject("offHours");
            off.put("min", round(prdMin));
            off.put("max", round(prdMax));
            off.put("note", prdMax > 0 ? String.format("운영 서버 작업 %.2f~%.2f MD 는 점검 시간(야간·휴일) 작업 — %s", prdMin, prdMax,
                    Yaml.str(iref, "offHoursNote")) : "운영 서버 작업 없음");
        }
        boolean external = intent.path("externalSystems").size() > 0;
        out.put("external", external);
        if (external) {
            out.put("externalNote", Yaml.str(ref, "externalNote"));
        }
        ArrayNode basis = Json.arr();
        basis.add(String.format("영향 항목 %d건을 종류별 단위 MD(가정치)로 합산", trace.path("impacts").size()));
        basis.add(String.format("산출물 수정(요구사항 %d, 화면설계 %d, TC %d)과 회귀 TC %d건 포함",
                artifacts.path("requirements").size(), artifacts.path("screens").size(), artifacts.path("tcs").size(),
                artifacts.path("regressionTcs").size()));
        if (artifacts.path("interfaces").size() + artifacts.path("batchJobs").size() > 0) {
            basis.add(String.format("인터페이스 정의서·배치 목록과 겹치는 연계 %d건·배치 %d건의 연계 시험·배치 회귀 포함",
                    artifacts.path("interfaces").size(), artifacts.path("batchJobs").size()));
        }
        basis.add(String.format("관리·버퍼 %.0f~%.0f%% 가산 → 참고 범위 %.2f~%.2f MD", buf[0] * 100, buf[1] * 100, min, max));
        if (external) {
            basis.add("외부 연계 작업은 범위 밖 — 별도 협의");
        }
        if (isInfra) {
            basis.add(String.format("인프라: 서버 %d대(운영 %d)를 작업 성격(%s)별 단위 MD 로, 검증·작업 문서%s%s 포함",
                    infra.path("servers").size(), infra.path("prodServers").asInt(), infra.path("natureLabel").asText(),
                    infra.path("appCoupled").asBoolean(false) ? "·앱 회귀" : "", infra.path("dbUpgrade").asBoolean(false) ? "·DB 리허설" : ""));
            if (infra.path("externalCosts").size() > 0) {
                basis.add("외부 비용(금액 비움, 사람이 확인): " + String.join(" / ", Json.strings(infra, "externalCosts")));
            }
        }
        basis.add("단위값은 가정치이며 팀 경험치로 보정 필요. 금액은 담당자가 계약 단가로 확정");
        out.set("basis", basis);
        return out;
    }

    private static double addArtifact(ArrayNode lines, String name, int n, double[] r) {
        ObjectNode l = Json.obj();
        l.put("item", name + " " + n + "건");
        l.put("type", "산출물");
        l.put("min", round(n * r[0]));
        l.put("max", round(n * r[1]));
        lines.add(l);
        return n * r[0];
    }

    private static double addFixed(ArrayNode lines, String name, double[] r) {
        return addFixed(lines, name, r, "인프라");
    }

    private static double addFixed(ArrayNode lines, String name, double[] r, String type) {
        ObjectNode l = Json.obj();
        l.put("item", name);
        l.put("type", type);
        l.put("min", r[0]);
        l.put("max", r[1]);
        lines.add(l);
        return r[0];
    }

    /** 인프라 역할 배분 — 앱과 묶이지 않으면 개발 몫을 인프라로 합친다. */
    private static List<Object> infraRoles(Map<String, Object> iref, boolean withDev) {
        List<Object> defs = Yaml.list(iref, "roles");
        if (withDev) {
            return defs;
        }
        double dev = 0;
        for (Object r : defs) {
            if ("DEV".equals(Yaml.str(r, "id"))) {
                dev = Yaml.num(r, "share", 0);
            }
        }
        List<Object> out = new java.util.ArrayList<>();
        for (Object r : defs) {
            String id = Yaml.str(r, "id");
            if ("DEV".equals(id)) {
                continue;
            }
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", id);
            m.put("name", Yaml.str(r, "name"));
            m.put("share", "INFRA".equals(id) ? Math.round((Yaml.num(r, "share", 0) + dev) * 100) / 100.0 : Yaml.num(r, "share", 0));
            out.add(m);
        }
        return out;
    }

    private static double lastMax(ArrayNode lines) {
        return lines.get(lines.size() - 1).path("max").asDouble();
    }

    static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
