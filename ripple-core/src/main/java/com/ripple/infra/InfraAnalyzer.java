package com.ripple.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 인프라 영향 정리(하네스) — TRACE 의 서버·구성요소·방화벽 영향을 운영 환경 구성 목록과 맞춰
 * 서버별 작업 방식(한 대씩·전환·중단)과 서비스 중단 시간, 앱 결합, 지원 종료, 외부 비용 항목을 규칙으로 계산한다.
 * AI 는 '어디를' 고를 뿐이고, 중단 여부·시간은 여기서 이중화 정보로 정한다.
 */
public final class InfraAnalyzer {
    private final InfraIndex infra;
    private final Map<String, Object> effortRef;

    public InfraAnalyzer(InfraIndex infra, Map<String, Object> effortRef) {
        this.infra = infra;
        this.effortRef = effortRef;
    }

    /** 변경 성격 — 업그레이드 > 패치 > 설정 > 방화벽 (서버 신규는 서버별 NEW). */
    public static String nature(List<String> types) {
        if (types.contains("INFRA_UPGRADE")) {
            return "UPGRADE";
        }
        if (types.contains("SECURITY_PATCH")) {
            return "PATCH";
        }
        if (types.contains("INFRA_CONFIG") || types.contains("INFRA_CAPACITY")) {
            return "CONFIG";
        }
        if (types.contains("NETWORK_POLICY")) {
            return "NETWORK";
        }
        return "CONFIG";
    }

    public static String natureLabel(String n) {
        return switch (n) {
            case "UPGRADE" -> "업그레이드";
            case "PATCH" -> "보안 패치";
            case "NETWORK" -> "접속 시험";
            case "NEW" -> "신규 구축";
            default -> "설정 변경";
        };
    }

    public ObjectNode analyze(JsonNode cr, JsonNode intent, JsonNode trace) {
        ObjectNode out = Json.obj();
        List<String> types = Json.strings(intent, "changeTypes");
        boolean infraTypes = InfraQueries.isInfra(intent);
        boolean security = types.contains("SECURITY_PATCH") || (Json.text(intent, "severity") != null);
        boolean hasApp = false;
        Set<String> targetComps = new LinkedHashSet<>(Json.strings(intent, "infraComponents"));
        List<JsonNode> serverImpacts = new ArrayList<>();
        ArrayNode network = Json.arr();
        for (JsonNode im : trace.path("impacts")) {
            String kind = Json.text(im, "kind");
            switch (kind == null ? "" : kind) {
                case "SERVER" -> serverImpacts.add(im);
                case "COMPONENT" -> targetComps.add(Json.text(im, "target"));
                case "NETWORK" -> {
                    ObjectNode n = network.addObject();
                    n.put("id", Json.text(im, "target"));
                    n.put("isNew", im.path("newItem").asBoolean(false));
                    InfraIndex.NetRule r = infra.network.get(Json.text(im, "target"));
                    n.put("purpose", r != null ? r.purpose() : Json.text(im, "change"));
                    n.put("env", r != null ? r.env() : "");
                    n.put("change", Json.text(im, "change"));
                }
                default -> hasApp = true;
            }
        }
        boolean anyInfraImpact = !serverImpacts.isEmpty() || network.size() > 0 || !targetComps.isEmpty();
        out.put("isInfra", infraTypes || anyInfraImpact);
        out.put("category", security ? "SECURITY" : (infraTypes || anyInfraImpact) ? "INFRA" : "APP");
        out.put("categoryLabel", security ? "보안" : (infraTypes || anyInfraImpact) ? "인프라" : "앱");
        out.put("withApp", hasApp);
        if (!(infraTypes || anyInfraImpact)) {
            return out;
        }
        String nature = nature(types);
        out.put("nature", nature);
        out.put("natureLabel", natureLabel(nature));
        out.put("severity", Json.text(intent, "severity"));

        LocalDate asOf = date(Json.text(cr, "requestDate"));
        ArrayNode comps = Json.arr();
        boolean appCoupled = false;
        Set<String> compTypes = new LinkedHashSet<>();
        List<String> eosPassed = new ArrayList<>();
        Set<String> costs = new LinkedHashSet<>();
        Map<String, Object> costRef = Yaml.map(Yaml.map(effortRef, "infra"), "externalCosts");
        for (String cid : targetComps) {
            InfraIndex.Component c = infra.components.get(cid);
            if (c == null) {
                continue;
            }
            ObjectNode o = comps.addObject();
            o.put("id", c.id());
            o.put("name", c.name());
            o.put("type", c.type());
            o.put("version", c.version());
            o.put("eos", c.eos());
            o.put("appCoupled", c.appCoupled());
            boolean passed = asOf != null && c.eos() != null && date(c.eos()) != null && date(c.eos()).isBefore(asOf);
            o.put("eosPassed", passed);
            if (passed) {
                eosPassed.add(c.name() + " " + c.version() + " (지원 종료 " + c.eos() + ")");
            }
            appCoupled |= c.appCoupled();
            compTypes.add(c.type());
            if ("CERT".equals(c.type()) && Yaml.str(costRef, "CERT") != null) {
                costs.add(Yaml.str(costRef, "CERT"));
            }
            if ("commercial".equals(c.license()) && !"CERT".equals(c.type()) && Yaml.str(costRef, "commercial") != null) {
                costs.add(Yaml.str(costRef, "commercial") + " — " + c.name());
            }
        }
        out.set("components", comps);
        out.put("appCoupled", appCoupled);
        out.set("componentTypes", Json.valueToTree(compTypes));
        out.set("eosPassed", Json.valueToTree(eosPassed));

        ArrayNode servers = Json.arr();
        int prd = 0;
        int prdNew = 0;
        int other = 0;
        int downtime = 0;
        List<String> downtimeServers = new ArrayList<>();
        for (JsonNode im : serverImpacts) {
            String sid = Json.text(im, "target");
            boolean isNew = im.path("newItem").asBoolean(false);
            InfraIndex.Server s = infra.servers.get(sid);
            String env = s != null ? s.env() : sid != null && sid.contains("-") ? sid.substring(0, sid.indexOf('-')) : "";
            ObjectNode o = servers.addObject();
            o.put("id", sid);
            o.put("env", env);
            o.put("role", s != null ? s.role() : "");
            o.put("isNew", isNew);
            String action = isNew ? "NEW" : nature;
            o.put("action", action);
            o.put("actionLabel", natureLabel(action));
            Set<String> changed = s == null ? Set.of() : infra.changedOn(s, targetComps);
            o.set("changed", Json.valueToTree(changed));
            int minutes = 0;
            String method;
            if (isNew) {
                method = "신규 서버 — 구축 후 서비스에 투입 (중단 없음)";
                costs.add(Yaml.str(costRef, "NEW_SERVER"));
            } else if (s == null) {
                method = "[확인 필요] 구성 목록에 없는 서버";
            } else if ("NETWORK".equals(action)) {
                method = "방화벽 반영 후 접속 시험 (서버 작업 없음)";
            } else if (!"PRD".equals(env) && !s.redundant()) {
                int m = maxMinutes(changed, "UPGRADE".equals(action));
                method = (m > 0 ? "단독 서버 — 작업 중 약 " + m + "분 사용 불가" : "단독 서버 — 설정 반영") + " (" + env + " 환경, 고객 영향 없음)";
            } else if ("DB-STANDBY".equals(s.role())) {
                method = "대기 서버 — 서비스와 분리된 상태에서 작업, 복제 확인 (중단 없음)";
            } else if ("BATCH".equals(s.role())) {
                method = "단독 배치 서버 — 배치가 돌지 않는 시간대에 작업 (고객 서비스 영향 없음)";
            } else if (s.redundant()) {
                method = "이중화(" + s.group() + ") — 한 대씩 작업, 서비스 중단 없음";
            } else if ("PRD".equals(env) && s.hasReplica() && "UPGRADE".equals(action)) {
                minutes = maxMinutes(changed, false);
                method = "대기 서버 " + s.replica() + " 를 먼저 작업한 뒤 전환 — 전환 중 약 " + minutes + "분 중단";
            } else {
                minutes = maxMinutes(changed, "UPGRADE".equals(action));
                method = minutes > 0 ? "단독 서버 — 작업 중 약 " + minutes + "분 중단" : "단독 서버 — 설정 반영 (중단 [확인 필요])";
            }
            o.put("method", method);
            if (!"PRD".equals(env)) {
                minutes = 0;
            }
            o.put("downtimeMinutes", minutes);
            if (minutes > 0) {
                downtime += minutes;
                downtimeServers.add(sid);
            }
            if ("PRD".equals(env)) {
                prd++;
                prdNew += isNew ? 1 : 0;
            } else {
                other++;
            }
        }
        out.set("servers", servers);
        out.set("network", network);
        out.put("prodServers", prd);
        out.put("prodNewServers", prdNew);
        out.put("otherServers", other);
        out.put("stagingTouched", serverImpacts.stream().anyMatch(im -> {
            InfraIndex.Server s = infra.servers.get(Json.text(im, "target"));
            return s != null && "STG".equals(s.env());
        }));
        ObjectNode dt = out.putObject("downtime");
        dt.put("required", downtime > 0);
        dt.put("minutes", downtime);
        dt.set("servers", Json.valueToTree(downtimeServers));
        dt.put("note", downtime > 0 ? "운영 서비스 중단 약 " + downtime + "분 (" + String.join(", ", downtimeServers)
                + ") — 정기 점검 시간 작업·고객 사전 승인 필요" : prd > 0 ? (prdNew > 0 ? "신규 서버는 구축 후 투입, 기존 운영 서버는 이중화되어 한 대씩 작업 — 서비스 중단 없음"
                : "운영 서버가 이중화되어 한 대씩 작업 — 서비스 중단 없음") : "운영 서버 작업 없음");
        out.set("externalCosts", Json.valueToTree(costs.stream().filter(x -> x != null).toList()));
        boolean majorRollback = "UPGRADE".equals(nature) && compTypes.stream().anyMatch(t -> List.of("OS", "DB", "RUNTIME").contains(t));
        out.put("majorUpgrade", majorRollback);
        out.put("dbUpgrade", "UPGRADE".equals(nature) && compTypes.contains("DB"));
        return out;
    }

    private int maxMinutes(Set<String> changed, boolean upgrade) {
        int m = 0;
        for (String cid : changed) {
            InfraIndex.Component c = infra.components.get(cid);
            if (c != null) {
                m = Math.max(m, upgrade ? c.upgradeMinutes() : c.restartMinutes());
            }
        }
        return m;
    }

    static LocalDate date(String s) {
        try {
            return s == null ? null : LocalDate.parse(s.strip());
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 산출물 보강 — 인프라 작업 문서(작업계획서·되돌리기 계획·결과 보고·구성 목록 갱신)와
     * 인프라 회귀 시험(이중화 절체·스모크·DB 전환)을 산출물 매핑에 더한다.
     */
    public static void enrichArtifacts(ObjectNode artifacts, JsonNode infraNode, com.ripple.index.ArtifactIndex index) {
        if (infraNode == null || !infraNode.path("isInfra").asBoolean(false)) {
            return;
        }
        ArrayNode docs = Json.arr();
        docs.add("작업계획서·되돌리기(롤백) 계획");
        if (infraNode.path("prodServers").asInt() > 0) {
            docs.add("변경관리위원회 승인 자료");
        }
        docs.add("작업 결과 보고서");
        docs.add("구성 목록(sample-infra/inventory.yaml) 갱신");
        artifacts.set("infraDocs", docs);
        Set<String> regression = new LinkedHashSet<>();
        artifacts.path("regressionTcs").forEach(t -> regression.add(t.asText()));
        Set<String> tcs = new LinkedHashSet<>();
        artifacts.path("tcs").forEach(t -> tcs.add(t.asText()));
        List<String> add = new ArrayList<>();
        boolean prdWas = false;
        for (JsonNode s : infraNode.path("servers")) {
            if ("PRD".equals(s.path("env").asText()) && "WAS".equals(s.path("role").asText())) {
                prdWas = true;
            }
        }
        if (infraNode.path("appCoupled").asBoolean(false) || prdWas) {
            add.add("TC-INF-002");
        }
        if (prdWas) {
            add.add("TC-INF-001");
        }
        if (infraNode.path("dbUpgrade").asBoolean(false) || infraNode.path("downtime").path("servers").toString().contains("DB")) {
            add.add("TC-INF-003");
        }
        for (String t : add) {
            if (index.testCases.containsKey(t) && !tcs.contains(t)) {
                regression.add(t);
            }
        }
        artifacts.set("regressionTcs", Json.valueToTree(new java.util.TreeSet<>(regression)));
    }
}
