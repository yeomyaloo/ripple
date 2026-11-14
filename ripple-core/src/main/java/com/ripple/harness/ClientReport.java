package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.Session;
import com.ripple.index.ArtifactIndex;
import com.ripple.spec.Spec;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import com.ripple.util.XlsxWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 고객사 제출용 보고서 데이터 — 화면(#/report)·PDF·엑셀이 같은 데이터를 쓴다.
 * 내부 정보(거부 횟수·프롬프트·정답셋 비교·하네스 기록)는 넣지 않는다.
 * 담당자 검토(review)가 있으면 사람이 확정한 값(범위·위험도·공수·단가)을 우선하고, 바뀐 것은 표시한다.
 * detail=false 면 영향 범위를 화면·기능·데이터 단위로 요약하고, true 면 부록에 소스·SQL 경로와 근거(파일:줄)까지 넣는다.
 */
public final class ClientReport {
    private static final Map<String, String> KIND = Map.of(
            "SCREEN", "화면", "SOURCE", "기능 로직", "SQL", "데이터 조회·저장", "TABLE", "테이블", "CODE", "공통코드",
            "SERVER", "서버", "COMPONENT", "인프라 구성요소", "NETWORK", "방화벽 정책");
    private static final List<String> KIND_ORDER = List.of("SCREEN", "SOURCE", "SQL", "TABLE", "CODE", "COMPONENT", "SERVER", "NETWORK");
    private static final Map<String, String> SCHEDULE_STATUS = Map.of("OK", "희망일 안에 가능", "TIGHT", "빠듯함", "LATE", "희망일보다 늦음",
            "NONE", "희망일 없음");
    private static final Map<String, String> SCOPE = Map.of("IN_SCOPE", "범위 내 (무상)", "CHANGE", "변경 (유상 협의)", "NEW", "신규 (견적)");
    /** 정액 계약 — 돈을 더 받지 않고 미착수 기능을 빼서 맞춘다. */
    private static final Map<String, String> SCOPE_FIXED = Map.of("IN_SCOPE", "범위 내 (무상)", "CHANGE", "변경 (범위 조정)", "NEW", "신규 (범위 조정)");

    private static String scopeLabel(String scope, Session s) {
        boolean fixed = s.effort != null && s.effort.path("tradeoff").path("primary").asBoolean(false);
        return (fixed ? SCOPE_FIXED : SCOPE).getOrDefault(scope, scope);
    }

    private final Spec spec;
    private final ArtifactIndex index;

    public ClientReport(Spec spec, ArtifactIndex index) {
        this.spec = spec;
        this.index = index;
    }

    public ObjectNode build(Session s, boolean detail) {
        if (!s.isComplete()) {
            throw new IllegalStateException("분석이 끝난 세션만 보고서를 만들 수 있습니다 (현재 " + s.phase + ")");
        }
        JsonNode rv = s.review == null ? Json.obj() : s.review;
        String status = rv.path("status").asText("DRAFT");
        ObjectNode o = Json.obj();

        // ---------------------------------------------------------------- 표지
        ObjectNode meta = o.putObject("meta");
        meta.put("project", Yaml.str(spec.project, "name"));
        meta.put("customer", rv.path("customer").asText(""));
        meta.put("crId", s.crId);
        meta.put("title", Json.text(s.cr, "title"));
        meta.put("department", Json.text(s.cr, "department"));
        meta.put("requester", Json.text(s.cr, "requester"));
        meta.put("requestDate", Json.text(s.cr, "requestDate"));
        meta.put("desiredDate", blank(Json.text(s.cr, "desiredDate")));
        meta.put("urgency", Json.text(s.cr, "urgency"));
        meta.put("content", Json.text(s.cr, "content"));
        meta.put("analyzedAt", s.completedAt);
        meta.put("sessionId", s.id);
        meta.put("specHash", s.specHash);
        meta.put("status", status);
        meta.put("statusLabel", switch (status) {
            case "APPROVED" -> "확정";
            case "REJECTED" -> "반려";
            default -> "초안 — 담당자 승인 전";
        });
        meta.put("reviewer", rv.path("reviewer").asText(""));
        meta.put("reviewedAt", rv.path("at").asText(""));
        meta.put("version", rv.path("history").size() == 0 ? "v0.1 (초안)" : "v1." + rv.path("history").size());
        meta.put("detail", detail);

        // ---------------------------------------------------------------- 판정 (사람 우선)
        String aiScope = Json.text(s.scope, "decision");
        String scope = rv.path("scopeDecision").asText(aiScope);
        String aiRisk = Json.text(s.risk, "level");
        String risk = rv.path("riskLevel").asText(aiRisk);
        double effMin = s.effort.path("min").asDouble();
        double effMax = s.effort.path("max").asDouble();
        Double finalMd = rv.has("finalMd") ? rv.path("finalMd").asDouble() : null;

        // ---------------------------------------------------------------- 영향 범위
        Map<String, List<ObjectNode>> groups = new LinkedHashMap<>();
        KIND_ORDER.forEach(k -> groups.put(k, new ArrayList<>()));
        int l3 = 0;
        int existing = 0;
        for (JsonNode im : s.trace.path("impacts")) {
            String kind = Json.text(im, "kind");
            ObjectNode it = Json.obj();
            it.put("kind", kind);
            it.put("kindLabel", KIND.getOrDefault(kind, kind));
            it.put("name", displayName(kind, Json.text(im, "target")));
            it.put("change", Json.text(im, "change"));
            it.put("isNew", im.path("newItem").asBoolean(false));
            String key = com.ripple.engine.Gates.key(im);
            String level = s.evidenceLevels == null ? "" : s.evidenceLevels.path(key).asText("");
            if (!im.path("newItem").asBoolean(false)) {
                existing++;
                l3 += "L3".equals(level) ? 1 : 0;
            }
            if (detail) {
                it.put("target", Json.text(im, "target"));
                it.put("evidence", blank(Json.text(im, "evidence")));
                it.put("level", level);
            }
            groups.computeIfAbsent(kind, k -> new ArrayList<>()).add(it);
        }
        ArrayNode impact = o.putArray("impacts");
        ArrayNode byKind = Json.arr();
        int total = 0;
        for (Map.Entry<String, List<ObjectNode>> g : groups.entrySet()) {
            if (g.getValue().isEmpty()) {
                continue;
            }
            ObjectNode grp = impact.addObject();
            grp.put("kind", g.getKey());
            grp.put("label", KIND.getOrDefault(g.getKey(), g.getKey()));
            ArrayNode items = grp.putArray("items");
            g.getValue().forEach(items::add);
            ObjectNode c = byKind.addObject();
            c.put("label", KIND.getOrDefault(g.getKey(), g.getKey()));
            c.put("count", g.getValue().size());
            total += g.getValue().size();
        }

        // ---------------------------------------------------------------- 공수·금액
        ObjectNode effort = o.putObject("effort");
        effort.put("min", effMin);
        effort.put("max", effMax);
        if (finalMd != null) {
            effort.put("final", finalMd);
        }
        ArrayNode roles = effort.putArray("roles");
        double amtMin = 0;
        double amtMax = 0;
        boolean priced = true;
        for (JsonNode r : s.effort.path("roles")) {
            ObjectNode ro = roles.addObject();
            double share = r.path("share").asDouble();
            ro.put("name", r.path("name").asText());
            ro.put("share", share);
            double mdMin = finalMd != null ? round(finalMd * share) : r.path("min").asDouble();
            double mdMax = finalMd != null ? round(finalMd * share) : r.path("max").asDouble();
            ro.put("mdMin", mdMin);
            ro.put("mdMax", mdMax);
            JsonNode price = rv.path("unitPrices").path(r.path("id").asText());
            if (price.isNumber()) {
                ro.put("unitPrice", price.asDouble());
                ro.put("amountMin", Math.round(mdMin * price.asDouble()));
                ro.put("amountMax", Math.round(mdMax * price.asDouble()));
                amtMin += mdMin * price.asDouble();
                amtMax += mdMax * price.asDouble();
            } else {
                priced = false;
            }
        }
        effort.put("priced", priced);
        if (priced) {
            effort.put("amountMin", Math.round(amtMin));
            effort.put("amountMax", Math.round(amtMax));
        }
        effort.put("external", s.effort.path("external").asBoolean(false));
        if (s.effort.has("externalNote")) {
            effort.put("externalNote", s.effort.path("externalNote").asText());
        }
        JsonNode prec = s.effort.path("precedents");
        ObjectNode pr = effort.putObject("precedents");
        pr.put("n", prec.path("n").asInt());
        pr.put("note", prec.path("note").asText(""));
        if (prec.has("median")) {
            pr.put("min", prec.path("min").asDouble());
            pr.put("max", prec.path("max").asDouble());
            pr.put("median", prec.path("median").asDouble());
        }
        ArrayNode prItems = pr.putArray("items");
        for (JsonNode p : prec.path("items")) {
            ObjectNode pi = prItems.addObject();
            pi.put("title", p.path("title").asText());
            pi.set("actualMd", p.path("actualMd"));
            if (detail) {
                pi.put("docId", p.path("docId").asText());
            }
        }

        // ---------------------------------------------------------------- 확인 요청 사항
        ArrayNode confirm = o.putArray("confirmations");
        List<String> qs = new ArrayList<>(Json.strings(s.intent, "questions"));
        for (String f : Json.strings(s.cr, "missingFields")) {
            qs.add("요청서 " + f + " 확인");
        }
        int open = 0;
        for (String q : qs) {
            ObjectNode c = confirm.addObject();
            c.put("question", q);
            String a = rv.path("answers").path(q).asText("");
            c.put("answer", a);
            open += a.isBlank() ? 1 : 0;
        }

        // ---------------------------------------------------------------- KPI
        ArrayNode kpis = o.putArray("kpis");
        kpi(kpis, "scope", "무상·유상", scopeLabel(scope, s), "",
                rv.has("scopeDecision") && !scope.equals(aiScope) ? "담당자 수정 (분석: " + scopeLabel(aiScope, s) + ")" : "계약 요구사항 원문 근거");
        kpi(kpis, "risk", "위험도", RiskCalculator.label(risk), "",
                rv.has("riskLevel") && !risk.equals(aiRisk) ? "담당자 수정 (규칙 " + RiskCalculator.label(aiRisk) + " " + s.risk.path("score").asInt() + "점)"
                        : "위험 요인 " + s.risk.path("factors").size() + "가지 합 " + s.risk.path("score").asInt() + "점");
        if (finalMd != null) {
            kpi(kpis, "effort", "확정 공수", fmt(finalMd), "MD", "참고 범위 " + fmt(effMin) + "~" + fmt(effMax) + " MD");
        } else {
            kpi(kpis, "effort", "참고 공수", fmt(effMin) + "~" + fmt(effMax), "MD", "사람·일, 관리 여유분 포함 · 확정 전");
        }
        kpi(kpis, "amount", "예상 금액", priced ? won(amtMin) + (Math.round(amtMin) == Math.round(amtMax) ? "" : "~" + won(amtMax)) : "단가 입력 전", priced ? "원" : "",
                priced ? "역할별 MD × 계약 단가" : "담당자가 단가를 입력하면 계산");
        JsonNode sch = s.schedule;
        if (sch != null && sch.has("releaseMin")) {
            String a = sch.path("releaseMin").asText().substring(5).replace('-', '/');
            String b = sch.path("releaseMax").asText().substring(5).replace('-', '/');
            kpi(kpis, "release", "운영 반영", a.equals(b) ? a : a + "~" + b, "",
                    SCHEDULE_STATUS.getOrDefault(sch.path("status").asText(), "") + (sch.path("emergency").asBoolean(false) ? " · 긴급 변경" : "")
                            + (sch.path("freezeMoved").asBoolean(false) ? " · 변경 동결 영향" : ""));
        } else {
            kpi(kpis, "release", "운영 반영", "—", "", "일정 계산 없음");
        }
        kpi(kpis, "impacts", "바꿀 곳", String.valueOf(total), "건", summary(byKind)
                + (existing == 0 ? "" : " · 위치 확인 " + Math.round(l3 * 100.0 / existing) + "%"));
        JsonNode inf = s.infra;
        boolean isInfra = inf != null && inf.path("isInfra").asBoolean(false);
        if (isInfra) {
            boolean down = inf.path("downtime").path("required").asBoolean(false);
            kpi(kpis, "downtime", "서비스 중단", down ? String.valueOf(inf.path("downtime").path("minutes").asInt()) : "없음", down ? "분" : "",
                    down ? "운영 " + String.join(", ", Json.strings(inf.path("downtime"), "servers")) + " · 점검 시간 작업" : "이중화 서버를 한 대씩 작업");
        } else {
            kpi(kpis, "artifacts", "고칠 문서", String.valueOf(s.artifacts.path("requirements").size() + s.artifacts.path("screens").size()
                    + s.artifacts.path("tcs").size()), "건", "회귀 테스트 " + s.artifacts.path("regressionTcs").size() + "건");
        }
        kpi(kpis, "confirm", "확인 요청", String.valueOf(open), "건", qs.isEmpty() ? "없음" : "전체 " + qs.size() + "건 중 미답변");

        // ---------------------------------------------------------------- 차트
        ObjectNode charts = o.putObject("charts");
        charts.set("impactByKind", byKind);
        ArrayNode rf = charts.putArray("riskFactors");
        for (JsonNode f : s.risk.path("factors")) {
            ObjectNode x = rf.addObject();
            x.put("name", f.path("name").asText());
            x.put("score", f.path("score").asInt());
            x.put("basis", f.path("basis").asText());
        }
        ObjectNode ec = charts.putObject("effort");
        ec.put("min", effMin);
        ec.put("max", effMax);
        if (finalMd != null) {
            ec.put("final", finalMd);
        }
        ArrayNode pts = ec.putArray("precedents");
        for (JsonNode p : prec.path("items")) {
            if (p.path("actualMd").isNumber()) {
                ObjectNode x = pts.addObject();
                x.put("label", p.path("title").asText());
                x.put("md", p.path("actualMd").asDouble());
            }
        }

        // ---------------------------------------------------------------- 범위·위험·산출물·개선
        ObjectNode sc = o.putObject("scope");
        sc.put("decision", scope);
        sc.put("label", scopeLabel(scope, s));
        sc.put("rationale", Json.text(s.scope, "rationale"));
        if (rv.has("scopeReason") && !scope.equals(aiScope)) {
            sc.put("reviewReason", rv.path("scopeReason").asText());
        }
        ArrayNode quotes = sc.putArray("quotes");
        for (JsonNode q : s.scope.path("quotes")) {
            ObjectNode x = quotes.addObject();
            x.put("id", Json.text(q, "requirementId"));
            x.put("text", Json.text(q, "text"));
        }
        for (JsonNode k : s.scope.path("knowledgeRefs")) {
            ObjectNode x = quotes.addObject();
            x.put("id", Json.text(k, "docId"));
            x.put("text", Json.text(k, "quote"));
        }
        // 정액 계약 맞교환 — 최종 판정이 변경·신규일 때만 (범위 내로 바뀌면 필요 없음)
        JsonNode to = s.effort.path("tradeoff");
        // 고객에게 나가는 문서라 계약 방식이 정액(primary)일 때만 — 유상 협의 계약에 삭감 후보를 보내지 않는다
        if (to.path("applicable").asBoolean(false) && to.path("primary").asBoolean(false) && ("CHANGE".equals(scope) || "NEW".equals(scope))) {
            ObjectNode t = o.putObject("tradeoff");
            for (String k : new String[] {"primary", "contractDoc", "need", "planMd", "covers", "shortfall", "headline"}) {
                t.set(k, to.path(k).deepCopy());
            }
            ArrayNode tp = t.putArray("plan");
            to.path("plan").forEach(x -> {
                ObjectNode y = tp.addObject();
                for (String k : new String[] {"id", "category", "name", "priority", "md", "note"}) {
                    y.set(k, x.path(k).deepCopy());
                }
            });
        }
        ObjectNode rk = o.putObject("risk");
        rk.put("level", risk);
        rk.put("label", RiskCalculator.label(risk));
        rk.put("score", s.risk.path("score").asInt());
        if (rv.has("riskReason") && !risk.equals(aiRisk)) {
            rk.put("reviewReason", rv.path("riskReason").asText());
        }
        ObjectNode ar = o.putObject("artifacts");
        ar.set("requirements", s.artifacts.path("requirements"));
        ar.set("screens", screenNames(s.artifacts.path("screens")));
        ar.put("testcases", s.artifacts.path("tcs").size());
        ar.put("regression", s.artifacts.path("regressionTcs").size());
        ArrayNode imp = o.putArray("improvements");
        if (s.improve != null) {
            for (JsonNode g : s.improve.path("suggestions")) {
                ObjectNode x = imp.addObject();
                x.put("title", g.path("title").asText());
                x.put("detail", g.path("detail").asText());
            }
        }
        // ---------------------------------------------------------------- 일정·운영 환경
        if (sch != null && sch.has("steps")) {
            ObjectNode so = o.putObject("schedule");
            so.put("mode", sch.path("mode").asText());
            so.put("status", sch.path("status").asText());
            so.put("statusLabel", SCHEDULE_STATUS.getOrDefault(sch.path("status").asText(), ""));
            so.put("note", sch.path("note").asText());
            so.put("releaseMin", sch.path("releaseMin").asText());
            so.put("releaseMax", sch.path("releaseMax").asText());
            so.put("completionMin", sch.path("completionMin").asText());
            so.put("completionMax", sch.path("completionMax").asText());
            if (sch.has("desiredDate")) {
                so.put("desiredDate", sch.path("desiredDate").asText());
            }
            if (sch.path("freezeMoved").asBoolean(false)) {
                so.put("freezeNote", sch.path("freezeNote").asText());
            }
            so.set("steps", sch.path("steps").deepCopy());
            so.set("basis", sch.path("basis").deepCopy());
        }
        if (isInfra) {
            ObjectNode io = o.putObject("infra");
            io.put("category", inf.path("categoryLabel").asText());
            io.put("nature", inf.path("natureLabel").asText());
            io.put("downtime", inf.path("downtime").path("required").asBoolean(false));
            io.put("downtimeNote", inf.path("downtime").path("note").asText());
            io.put("prodServers", inf.path("prodServers").asInt());
            io.put("otherServers", inf.path("otherServers").asInt());
            io.put("appCoupled", inf.path("appCoupled").asBoolean(false));
            io.set("eosPassed", inf.path("eosPassed").deepCopy());
            ArrayNode sv = io.putArray("servers");
            for (JsonNode x : inf.path("servers")) {
                ObjectNode y = sv.addObject();
                for (String k : List.of("id", "env", "role", "actionLabel", "method")) {
                    y.put(k, x.path(k).asText());
                }
                y.put("isNew", x.path("isNew").asBoolean(false));
                y.put("downtimeMinutes", x.path("downtimeMinutes").asInt());
            }
            io.set("network", inf.path("network").deepCopy());
        }
        if (s.context != null) {
            ObjectNode lk = o.putObject("links");
            ArrayNode li = lk.putArray("items");
            for (JsonNode f : s.context.path("interfaces")) {
                ObjectNode x = li.addObject();
                x.put("kind", "외부 연계");
                x.put("name", f.path("id").asText() + " " + f.path("name").asText());
                x.put("detail", f.path("partner").asText() + " · " + f.path("method").asText() + (f.path("direct").asBoolean(false) ? " — 상대 기관 시험 필요" : ""));
            }
            for (JsonNode b : s.context.path("batches")) {
                ObjectNode x = li.addObject();
                x.put("kind", "배치");
                x.put("name", b.path("id").asText() + " " + b.path("name").asText());
                x.put("detail", b.path("cycle").asText() + " — 회귀 실행");
            }
            ArrayNode ad = lk.putArray("advisories");
            for (JsonNode a : s.context.path("advisories")) {
                ObjectNode x = ad.addObject();
                x.put("name", (a.path("cve").asText("") + " " + a.path("title").asText("")).strip());
                x.put("component", a.path("component").asText("—"));
                x.put("installed", a.path("installed").asText("—"));
                x.put("affected", a.path("affected").asText("—"));
                x.put("fixedIn", a.path("fixedIn").asText("—"));
                x.put("verdict", a.path("verdictLabel").asText());
            }
        }
        ArrayNode costs = effort.putArray("otherCosts");
        s.effort.path("externalCosts").forEach(c -> costs.add(c.asText()));
        if (s.effort.has("offHours") && s.effort.path("offHours").path("max").asDouble() > 0) {
            costs.add(s.effort.path("offHours").path("note").asText());
        }
        o.put("note", rv.path("note").asText(""));
        o.put("disclaimer", "본 보고서는 정적 분석과 규칙 기반 계산으로 작성되었으며, 공수·금액은 담당자 확정 값을 기준으로 합니다. "
                + "[확인 필요] 표시는 요청서만으로 알 수 없어 확인이 필요한 사항입니다.");
        return o;
    }

    // ------------------------------------------------------------------ 엑셀

    public byte[] xlsx(ObjectNode r) {
        return xlsx(r, "all");
    }

    /** 탭별 내려받기 — section: all · impact · scope · risk(위험도+공수) · artifacts · confirm. 요약 시트는 항상 맨 앞. */
    public byte[] xlsx(ObjectNode r, String section) {
        java.util.function.Predicate<String> want = k -> "all".equals(section) || k.equals(section);
        XlsxWriter w = new XlsxWriter();
        JsonNode m = r.path("meta");
        XlsxWriter.Sheet sum = w.sheet("요약").widths(18, 28, 46);
        sum.styled(XlsxWriter.TITLE, "영향도 분석 보고서 — " + m.path("crId").asText() + " " + m.path("title").asText());
        sum.row(m.path("project").asText() + (m.path("customer").asText().isBlank() ? "" : " · " + m.path("customer").asText()),
                "", "상태: " + m.path("statusLabel").asText() + " · " + m.path("version").asText());
        sum.blank();
        sum.styled(XlsxWriter.HEADER, "지표", "값", "설명");
        for (JsonNode k : r.path("kpis")) {
            sum.row(k.path("label").asText(), (k.path("value").asText() + " " + k.path("unit").asText()).strip(), k.path("note").asText());
        }
        sum.blank();
        sum.styled(XlsxWriter.HEADER, "요청 정보", "", "");
        for (String[] f : new String[][] {{"요청 부서", "department"}, {"요청자", "requester"}, {"요청일", "requestDate"}, {"희망 완료일", "desiredDate"},
                {"긴급도", "urgency"}, {"분석 일시", "analyzedAt"}, {"검토자", "reviewer"}, {"검토 일시", "reviewedAt"}}) {
            sum.row(f[0], m.path(f[1]).asText());
        }
        sum.styled(XlsxWriter.WRAP, "요청 내용", m.path("content").asText());

        boolean detail = m.path("detail").asBoolean();
        if (want.test("impact")) {
        XlsxWriter.Sheet im = w.sheet("영향 범위").freeze(1);
        if (detail) {
            im.widths(14, 34, 40, 8, 44, 8).styled(XlsxWriter.HEADER, "구분", "대상", "변경 내용", "신규", "근거(파일:줄)", "근거 수준");
        } else {
            im.widths(16, 40, 48, 8).styled(XlsxWriter.HEADER, "구분", "대상", "변경 내용", "신규");
        }
        for (JsonNode g : r.path("impacts")) {
            for (JsonNode it : g.path("items")) {
                if (detail) {
                    im.styled(XlsxWriter.WRAP, g.path("label").asText(), it.path("name").asText(), it.path("change").asText(),
                            it.path("isNew").asBoolean() ? "신규" : "", it.path("evidence").asText(), it.path("level").asText());
                } else {
                    im.styled(XlsxWriter.WRAP, g.path("label").asText(), it.path("name").asText(), it.path("change").asText(),
                            it.path("isNew").asBoolean() ? "신규" : "");
                }
            }
        }

        }
        if (want.test("scope")) {
        XlsxWriter.Sheet sc = w.sheet("무상·유상 판정").widths(16, 90);
        JsonNode s = r.path("scope");
        sc.styled(XlsxWriter.HEADER, "판정", s.path("label").asText());
        sc.styled(XlsxWriter.WRAP, "판단 근거", s.path("rationale").asText());
        if (s.has("reviewReason")) {
            sc.styled(XlsxWriter.WRAP, "담당자 수정 사유", s.path("reviewReason").asText());
        }
        sc.blank().styled(XlsxWriter.HEADER, "근거 원문", "");
        for (JsonNode q : s.path("quotes")) {
            sc.styled(XlsxWriter.WRAP, q.path("id").asText(), q.path("text").asText());
        }

        }
        if (want.test("risk")) {
        XlsxWriter.Sheet rk = w.sheet("위험도").widths(22, 8, 70).freeze(2);
        rk.styled(XlsxWriter.HEADER, "위험도 " + r.path("risk").path("label").asText(), r.path("risk").path("score").asInt(), "규칙 점수 (요인 합)");
        rk.styled(XlsxWriter.HEADER, "요인", "점수", "근거");
        for (JsonNode f : r.path("charts").path("riskFactors")) {
            rk.styled(XlsxWriter.WRAP, f.path("name").asText(), f.path("score").asInt(), f.path("basis").asText());
        }

        XlsxWriter.Sheet ef = w.sheet("공수·금액").widths(18, 10, 12, 12, 14, 16, 16).freeze(1);
        JsonNode e = r.path("effort");
        ef.styled(XlsxWriter.HEADER, "역할", "배분", "MD 최소", "MD 최대", "단가(MD당)", "금액 최소", "금액 최대");
        for (JsonNode ro : e.path("roles")) {
            ef.row(ro.path("name").asText(), ro.path("share").asDouble(), ro.path("mdMin").asDouble(), ro.path("mdMax").asDouble(),
                    ro.has("unitPrice") ? ro.path("unitPrice").asDouble() : "[단가 입력]",
                    ro.has("amountMin") ? ro.path("amountMin").asLong() : "[담당자 확정]",
                    ro.has("amountMax") ? ro.path("amountMax").asLong() : "");
        }
        ef.blank();
        ef.row("참고 범위 (MD)", "", e.path("min").asDouble(), e.path("max").asDouble());
        if (e.has("final")) {
            ef.row("확정 공수 (MD)", "", e.path("final").asDouble());
        }
        if (e.path("priced").asBoolean()) {
            ef.row("예상 금액 (원)", "", "", "", "", e.path("amountMin").asLong(), e.path("amountMax").asLong());
        }
        if (e.has("externalNote")) {
            ef.styled(XlsxWriter.WRAP, "외부 연계", e.path("externalNote").asText());
        }
        ef.styled(XlsxWriter.WRAP, "유사 과거 사례", e.path("precedents").path("note").asText());
        for (JsonNode c : e.path("otherCosts")) {
            ef.styled(XlsxWriter.WRAP, "공수 외 비용", c.asText() + " — [확인 필요]");
        }

        }
        if (want.test("schedule") && r.has("schedule")) {
            JsonNode sc = r.path("schedule");
            XlsxWriter.Sheet sh = w.sheet("작업 일정").widths(22, 24, 24, 50).freeze(4);
            sh.styled(XlsxWriter.HEADER, "희망일 대비", sc.path("statusLabel").asText(), "", sc.path("note").asText());
            sh.styled(XlsxWriter.WRAP, "방식", sc.path("mode").asText());
            sh.blank();
            sh.styled(XlsxWriter.HEADER, "단계", "빠르면", "늦으면", "비고");
            for (JsonNode st : sc.path("steps")) {
                sh.styled(XlsxWriter.WRAP, st.path("name").asText(), st.path("fromMin").asText() + " ~ " + st.path("toMin").asText(),
                        st.path("fromMax").asText() + " ~ " + st.path("toMax").asText(), st.path("note").asText());
            }
            sh.blank();
            for (JsonNode b : sc.path("basis")) {
                sh.styled(XlsxWriter.WRAP, "근거", b.asText());
            }
        }
        if (want.test("impact") && r.has("infra")) {
            JsonNode in = r.path("infra");
            XlsxWriter.Sheet iv = w.sheet("운영 환경").widths(16, 8, 12, 12, 60, 10).freeze(3);
            iv.styled(XlsxWriter.HEADER, "서비스 중단", in.path("downtime").asBoolean() ? "필요" : "없음", "", "", in.path("downtimeNote").asText());
            iv.blank();
            iv.styled(XlsxWriter.HEADER, "서버", "환경", "역할", "작업", "작업 방식", "중단(분)");
            for (JsonNode x : in.path("servers")) {
                iv.styled(XlsxWriter.WRAP, x.path("id").asText() + (x.path("isNew").asBoolean() ? " (신규)" : ""), x.path("env").asText(),
                        x.path("role").asText(), x.path("actionLabel").asText(), x.path("method").asText(), x.path("downtimeMinutes").asInt());
            }
            if (in.path("network").size() > 0) {
                iv.blank().styled(XlsxWriter.HEADER, "방화벽 정책", "환경", "", "", "용도 · 변경", "");
                for (JsonNode n : in.path("network")) {
                    iv.styled(XlsxWriter.WRAP, n.path("id").asText(), n.path("env").asText(), "", "", n.path("purpose").asText() + " · "
                            + n.path("change").asText(), "");
                }
            }
        }
        if (want.test("artifacts")) {
        XlsxWriter.Sheet ar = w.sheet("고칠 문서").widths(22, 80);
        JsonNode a = r.path("artifacts");
        ar.styled(XlsxWriter.HEADER, "산출물 수정", "");
        ar.row("요구사항", String.join(", ", Json.strings(a, "requirements")));
        List<String> screens = new ArrayList<>();
        a.path("screens").forEach(x -> screens.add(x.asText()));
        ar.styled(XlsxWriter.WRAP, "화면설계서", String.join(", ", screens));
        ar.row("테스트케이스", a.path("testcases").asInt() + "건 수정·수행, 회귀 " + a.path("regression").asInt() + "건");
        }
        if (want.test("confirm")) {
        XlsxWriter.Sheet ar = w.sheet("확인 요청").widths(40, 60);
        ar.styled(XlsxWriter.HEADER, "확인 요청 사항", "답변");
        for (JsonNode c : r.path("confirmations")) {
            ar.styled(XlsxWriter.WRAP, c.path("question").asText(), c.path("answer").asText().isBlank() ? "[확인 필요]" : c.path("answer").asText());
        }
        }
        if ("all".equals(section)) {
        XlsxWriter.Sheet ar = w.sheet("개선 제안").widths(30, 80);
        ar.styled(XlsxWriter.HEADER, "개선 제안 (참고)", "");
        for (JsonNode g : r.path("improvements")) {
            ar.styled(XlsxWriter.WRAP, g.path("title").asText(), g.path("detail").asText());
        }
        }
        sum.blank().styled(XlsxWriter.WRAP, "안내", r.path("disclaimer").asText());
        return w.toBytes();
    }

    // ------------------------------------------------------------------ 보조

    private String displayName(String kind, String target) {
        if (target == null) {
            return "";
        }
        switch (kind) {
            case "SCREEN" -> {
                ArtifactIndex.Screen sc = index.screens.get(target);
                return sc == null ? target : target + " " + sc.name();
            }
            case "SOURCE" -> {
                for (ArtifactIndex.Program p : index.programs.values()) {
                    if (p.path() != null && !p.path().isBlank() && (target.endsWith(p.path()) || p.path().endsWith(target))) {
                        return p.name();
                    }
                }
                String f = target.substring(target.lastIndexOf('/') + 1);
                return f.replaceAll("\\.[A-Za-z]+$", "");
            }
            default -> {
                return target;
            }
        }
    }

    private ArrayNode screenNames(JsonNode ids) {
        ArrayNode a = Json.arr();
        for (JsonNode id : ids) {
            a.add(displayName("SCREEN", id.asText()));
        }
        return a;
    }

    private static void kpi(ArrayNode a, String key, String label, String value, String unit, String note) {
        ObjectNode k = a.addObject();
        k.put("key", key);
        k.put("label", label);
        k.put("value", value);
        k.put("unit", unit);
        k.put("note", note);
    }

    private static String summary(ArrayNode byKind) {
        List<String> p = new ArrayList<>();
        byKind.forEach(k -> p.add(k.path("label").asText() + " " + k.path("count").asInt()));
        return String.join(" · ", p);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? "[확인 필요]" : s;
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(round(v));
    }

    private static String won(double v) {
        return String.format("%,d", Math.round(v));
    }
}
