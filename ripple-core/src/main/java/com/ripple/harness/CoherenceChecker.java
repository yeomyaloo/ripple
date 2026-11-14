package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.util.List;

/**
 * 정합성 점검(COHERENCE) — 단계 간 모순 17종과 [확인 필요] 빈칸 수. 거부하지 않고 경고만 한다.
 * C17 은 범위 판정이 신규/변경 경계 규칙과 다를 때(override 사유를 적은 경우) — 담당자 확인 대상.
 * C14~C16 은 현장 문서: 외부 연계 영향인데 연계 대상 없음, 같은 곳 1·2등급 장애 이력, 확인 안 되는 취약점 공지.
 * C10~C13 은 일정·인프라: 희망 완료일 초과, 운영 서비스 중단, 보안 심각도 누락, 인프라 유형인데 인프라 영향 없음.
 */
public final class CoherenceChecker {

    public ObjectNode check(Session s) {
        ArrayNode warnings = Json.arr();
        List<String> types = Json.strings(s.intent, "changeTypes");
        String decision = Json.text(s.scope, "decision");
        int newItems = 0;
        boolean hasCode = false;
        boolean hasSql = false;
        boolean columnChange = false;
        for (JsonNode im : s.trace.path("impacts")) {
            String kind = Json.text(im, "kind");
            if (im.path("newItem").asBoolean(false)) {
                newItems++;
            }
            if ("CODE".equals(kind)) {
                hasCode = true;
            }
            if ("SQL".equals(kind)) {
                hasSql = true;
            }
            if ("TABLE".equals(kind) && !im.path("newItem").asBoolean(false)
                    && String.valueOf(Json.text(im, "change")).contains("컬럼")) {
                columnChange = true;
            }
        }
        if ("IN_SCOPE".equals(decision) && types.contains("NEW_FEATURE")) {
            warn(warnings, "C1", "범위 내 판정인데 변경유형에 신규 기능이 있습니다");
        }
        String override = Json.text(s.scope.path("boundary"), "override");
        if (override != null && !override.isBlank()) {
            warn(warnings, "C17", "범위 판정(" + decision + ")이 신규/변경 경계 규칙과 다릅니다 — 사유: " + override + " · 담당자가 확인해 확정하세요");
        }
        if (types.contains("DEFECT_FIX") && !"IN_SCOPE".equals(decision)) {
            warn(warnings, "C2", "결함 수정인데 유상(" + decision + ") 판정입니다");
        }
        if ("NEW".equals(decision) && newItems == 0) {
            warn(warnings, "C3", "신규 판정인데 신규 구성요소(newItem)가 없습니다 — 변경(CHANGE)으로 볼 여지 검토");
        }
        if (types.contains("CODE_VALUE_ADD") && !hasCode) {
            warn(warnings, "C4", "코드값 추가인데 공통코드 영향이 없습니다");
        }
        if (columnChange && !hasSql) {
            warn(warnings, "C5", "테이블 컬럼 변경인데 SQL 영향이 없습니다");
        }
        if (types.contains("EXTERNAL_INTEGRATION") && s.intent.path("externalSystems").size() == 0) {
            warn(warnings, "C6", "외부 연계 유형인데 연계 대상이 없습니다");
        }
        if (types.contains("POLICY_VALUE_CHANGE")
                && (Json.text(s.intent, "policyConstant") == null || Json.text(s.intent, "newPolicyValue") == null)) {
            warn(warnings, "C7", "정책값 변경인데 정책 상수 또는 새 값이 비어 있습니다 [확인 필요]");
        }
        if ("HIGH".equals(Json.text(s.risk, "level")) && s.effort.path("max").asDouble() < 3.0) {
            warn(warnings, "C8", "위험도 상인데 참고 소요 범위가 작습니다(최대 " + s.effort.path("max").asDouble() + " MD)");
        }
        String gap = s.effort.path("precedents").path("gap").asText("NONE");
        if ("BELOW".equals(gap) || "ABOVE".equals(gap)) {
            warn(warnings, "C9", s.effort.path("precedents").path("note").asText());
        }
        JsonNode sch = s.schedule;
        if (sch != null && ("LATE".equals(sch.path("status").asText()) || "TIGHT".equals(sch.path("status").asText()))) {
            warn(warnings, "C10", sch.path("note").asText());
        }
        JsonNode inf = s.infra;
        boolean infra = inf != null && inf.path("isInfra").asBoolean(false);
        if (infra && inf.path("downtime").path("required").asBoolean(false)) {
            warn(warnings, "C11", inf.path("downtime").path("note").asText() + " (계약 제8조④)");
        }
        boolean secBlank = types.contains("SECURITY_PATCH") && Json.text(s.intent, "severity") == null;
        if (secBlank) {
            warn(warnings, "C12", "보안 조치인데 심각도가 비어 있습니다 — 긴급 변경 여부·위험도가 달라집니다 [확인 필요]");
        }
        boolean infraType = com.ripple.infra.InfraQueries.isInfra(s.intent);
        if (infraType && (inf == null || (inf.path("servers").size() == 0 && inf.path("network").size() == 0))) {
            warn(warnings, "C13", "인프라·보안 유형인데 서버·방화벽 영향이 없습니다 — 작업할 서버를 확인하세요");
        }
        JsonNode ctx = s.context;
        List<String> direct = new java.util.ArrayList<>();
        if (ctx != null) {
            ctx.path("interfaces").forEach(f -> {
                if (f.path("direct").asBoolean(false)) {
                    direct.add(f.path("id").asText() + "(" + f.path("partner").asText() + ")");
                }
            });
        }
        if (!direct.isEmpty() && s.intent.path("externalSystems").size() == 0) {
            List<String> ids = direct;
            warn(warnings, "C14", "외부 연계 " + String.join(", ", ids) + " 에 영향이 있는데 외부 연계 대상이 비어 있습니다 — 상대 기관 시험·일정 확인");
        }
        if (ctx != null) {
            int serious = 0;
            List<String> ids = new java.util.ArrayList<>();
            for (JsonNode i : ctx.path("incidents")) {
                ids.add(i.path("docId").asText());
                if (i.path("severity").asInt(9) <= 2) {
                    serious++;
                }
            }
            if (serious > 0) {
                warn(warnings, "C15", "같은 곳에서 난 1·2등급 장애 이력 " + serious + "건 (" + String.join(", ", ids)
                        + ") — 재발 방지 항목을 시험에 넣으세요");
            }
            for (JsonNode a : ctx.path("advisories")) {
                if ("UNKNOWN".equals(a.path("verdict").asText())) {
                    warn(warnings, "C16", a.path("cve").asText(a.path("component").asText()) + " " + a.path("verdictLabel").asText());
                }
            }
        }
        int blanks = 0;
        if (secBlank) {
            blanks++;
        }
        if (types.contains("POLICY_VALUE_CHANGE") && Json.text(s.intent, "newPolicyValue") == null) {
            blanks++;
        }
        if (Json.text(s.cr, "desiredDate") == null || Json.text(s.cr, "desiredDate").isBlank()) {
            blanks++;
        }
        blanks += s.intent.path("questions").size();
        for (JsonNode im : s.trace.path("impacts")) {
            if (!im.path("newItem").asBoolean(false) && (Json.text(im, "evidence") == null)) {
                blanks++;
            }
        }
        ObjectNode out = Json.obj();
        out.set("warnings", warnings);
        out.put("blanks", blanks);
        return out;
    }

    private static void warn(ArrayNode a, String code, String msg) {
        ObjectNode w = Json.obj();
        w.put("code", code);
        w.put("message", msg);
        a.add(w);
    }
}
