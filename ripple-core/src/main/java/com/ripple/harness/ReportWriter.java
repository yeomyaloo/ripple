package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.Gates;
import com.ripple.engine.Session;
import com.ripple.index.ArtifactIndex;
import com.ripple.util.Json;
import java.util.List;

/** 영향도 분석서(Markdown). 근거 없는 칸은 지어내지 않고 [확인 필요] 로 남긴다. */
public final class ReportWriter {
    public static final String BLANK = "[확인 필요]";
    private static final java.util.Map<String, String> KIND_LABEL = java.util.Map.of(
            "SOURCE", "소스", "SQL", "SQL", "SCREEN", "화면", "TABLE", "테이블", "CODE", "공통코드",
            "SERVER", "서버", "COMPONENT", "인프라 구성요소", "NETWORK", "방화벽 정책");
    private static final java.util.Map<String, String> SCOPE_LABEL = java.util.Map.of(
            "IN_SCOPE", "범위 내 (추가 비용 없음)", "CHANGE", "변경 (유상 협의)", "NEW", "신규 (유상 협의)");

    private final ArtifactIndex index;

    public ReportWriter(ArtifactIndex index) {
        this.index = index;
    }

    public String render(Session s, String generatedAt) {
        StringBuilder md = new StringBuilder();
        JsonNode cr = s.cr;
        md.append("# 영향도 분석서 — ").append(v(cr, "crId")).append(" ").append(v(cr, "title")).append("\n\n");
        md.append("| 항목 | 내용 |\n|---|---|\n");
        row(md, "CR 번호", v(cr, "crId"));
        row(md, "요청 부서 / 요청자", v(cr, "department") + " / " + v(cr, "requester"));
        row(md, "요청일 / 희망 완료일", v(cr, "requestDate") + " / " + v(cr, "desiredDate"));
        row(md, "긴급도", v(cr, "urgency"));
        row(md, "분석 일시", generatedAt);
        row(md, "분석 모드", s.mode);
        row(md, "스펙 지문", "`" + s.specHash + "`");
        md.append('\n');

        md.append("## 1. 요청 요약\n\n");
        md.append("> ").append(v(cr, "content").replace("\n", "\n> ")).append("\n\n");
        md.append("- 요청 사유: ").append(v(cr, "reason")).append('\n');
        md.append("- 변경 유형: ").append(String.join(", ", Json.strings(s.intent, "changeTypes"))).append('\n');
        md.append("- 키워드: ").append(String.join(", ", Json.strings(s.intent, "keywords"))).append('\n');
        if (Json.text(s.intent, "valueSet") != null) {
            md.append("- 값 집합: ").append(Json.text(s.intent, "valueSet")).append(" + ")
                    .append(String.join(", ", Json.strings(s.intent, "newValues"))).append('\n');
        }
        if (Json.strings(s.intent, "changeTypes").contains("POLICY_VALUE_CHANGE")) {
            md.append("- 정책값: ").append(orBlank(Json.text(s.intent, "policyConstant"))).append(" → ")
                    .append(orBlank(Json.text(s.intent, "newPolicyValue"))).append('\n');
        }
        if (s.intent.path("externalSystems").size() > 0) {
            md.append("- 외부 연계: ").append(String.join(", ", Json.strings(s.intent, "externalSystems"))).append('\n');
        }
        if (s.infra != null && s.infra.path("isInfra").asBoolean(false)) {
            md.append("- 분류: **").append(s.infra.path("categoryLabel").asText()).append("**")
                    .append(s.infra.path("withApp").asBoolean(false) ? " (+ 앱 수정)" : "").append(" · 작업 성격 ")
                    .append(s.infra.path("natureLabel").asText()).append('\n');
            if (s.intent.path("infraComponents").size() > 0) {
                md.append("- 인프라 구성요소: ").append(String.join(", ", Json.strings(s.intent, "infraComponents")));
                if (Json.text(s.intent, "targetVersion") != null) {
                    md.append(" → ").append(Json.text(s.intent, "targetVersion"));
                }
                md.append('\n');
            }
            if (Json.text(s.intent, "severity") != null || s.intent.path("cves").size() > 0) {
                md.append("- 보안 심각도: ").append(orBlank(Json.text(s.intent, "severity")))
                        .append(s.intent.path("cves").size() > 0 ? " (" + String.join(", ", Json.strings(s.intent, "cves")) + ")" : "").append('\n');
            }
        }
        md.append('\n');

        md.append("## 2. 영향 범위\n\n");
        md.append("| 구분 | 대상 | 변경 내용 | 근거 | 근거 수준 |\n|---|---|---|---|---|\n");
        for (JsonNode im : s.trace.path("impacts")) {
            String k = Gates.key(im);
            String level = s.evidenceLevels == null ? "" : s.evidenceLevels.path(k).asText("");
            String target = Json.text(im, "target");
            if ("SCREEN".equals(Json.text(im, "kind")) && index.screens.containsKey(target)) {
                target = target + " " + index.screens.get(target).name();
            }
            md.append("| ").append(KIND_LABEL.getOrDefault(Json.text(im, "kind"), "?"))
                    .append(im.path("newItem").asBoolean(false) ? " (신규)" : "")
                    .append(" | `").append(target).append("` | ").append(cell(Json.text(im, "change")))
                    .append(" | ").append(Json.text(im, "evidence") == null
                            ? (im.path("newItem").asBoolean(false) ? "신규" : BLANK) : "`" + Json.text(im, "evidence") + "`")
                    .append(" | ").append(level).append(" |\n");
        }
        md.append("\n근거 수준: L3 그래프 확인 / L2 줄 인용 / L1 주장(근거 없음) / NEW 신규 — 올려 잡지 않는다(Don't round up).\n\n");
        if (s.trace.path("excluded").size() > 0) {
            md.append("**확인 후 제외(cleared)**\n\n| 대상 | 제외 사유 |\n|---|---|\n");
            for (JsonNode ex : s.trace.path("excluded")) {
                md.append("| `").append(Json.text(ex, "target")).append("` | ").append(cell(Json.text(ex, "reason"))).append(" |\n");
            }
            md.append('\n');
        }

        infraSection(md, s);
        contextSection(md, s);

        md.append("## 3. 계약 범위 판정\n\n");
        md.append("- 판정: **").append(SCOPE_LABEL.getOrDefault(Json.text(s.scope, "decision"), BLANK)).append("**\n");
        md.append("- 판단 근거: ").append(v(s.scope, "rationale")).append("\n\n");
        if (s.scope.path("quotes").size() > 0) {
            for (JsonNode q : s.scope.path("quotes")) {
                md.append("> **").append(Json.text(q, "requirementId")).append("** ").append(Json.text(q, "text")).append("\n\n");
            }
        } else {
            md.append("관련 기준선 요구사항 없음 (신규).\n\n");
        }
        knowledgeRefs(md, s.scope);

        md.append("## 4. 산출물 수정 대상 (").append(s.artifacts.path("rule").asText()).append(")\n\n");
        md.append("| 구분 | 대상 |\n|---|---|\n");
        row(md, "요구사항 정의서", list(s.artifacts.path("requirements")));
        row(md, "화면설계서", list(s.artifacts.path("screens")));
        row(md, "테스트케이스", list(s.artifacts.path("tcs")));
        row(md, "회귀 테스트", list(s.artifacts.path("regressionTcs")));
        row(md, "프로그램", list(s.artifacts.path("programs")));
        if (s.artifacts.has("infraDocs")) {
            row(md, "인프라 작업 문서", list(s.artifacts.path("infraDocs")));
        }
        md.append('\n');

        md.append("## 5. 위험도\n\n");
        md.append("**").append(RiskCalculator.label(s.risk.path("level").asText())).append("** (")
                .append(s.risk.path("score").asInt()).append("점, 규칙 기반)\n\n");
        md.append("| 요인 | 점수 | 근거 |\n|---|---|---|\n");
        for (JsonNode f : s.risk.path("factors")) {
            md.append("| ").append(f.path("name").asText()).append(" | ").append(f.path("score").asInt()).append(" | ")
                    .append(cell(f.path("basis").asText())).append(" |\n");
        }
        md.append('\n');

        md.append("## 6. 추가 소요 참고 범위\n\n");
        md.append("> 단위값은 가정치입니다. 도구는 참고 범위와 근거까지만 만들고, **총액은 담당자가 확정**합니다.\n\n");
        md.append("| 항목 | 구분 | 최소 MD | 최대 MD |\n|---|---|---|---|\n");
        for (JsonNode l : s.effort.path("lines")) {
            md.append("| ").append(cell(l.path("item").asText())).append(" | ").append(l.path("type").asText()).append(" | ")
                    .append(fmt(l.path("min").asDouble())).append(" | ").append(fmt(l.path("max").asDouble())).append(" |\n");
        }
        md.append("| 소계 |  | ").append(fmt(s.effort.path("subtotalMin").asDouble())).append(" | ")
                .append(fmt(s.effort.path("subtotalMax").asDouble())).append(" |\n");
        md.append("| **참고 범위 (관리·버퍼 포함)** |  | **").append(fmt(s.effort.path("min").asDouble())).append("** | **")
                .append(fmt(s.effort.path("max").asDouble())).append("** |\n\n");
        md.append("| 역할 | 배분 | MD 범위 | 단가(MD당) | 금액 |\n|---|---|---|---|---|\n");
        for (JsonNode r : s.effort.path("roles")) {
            md.append("| ").append(r.path("name").asText()).append(" | ").append(Math.round(r.path("share").asDouble() * 100))
                    .append("% | ").append(fmt(r.path("min").asDouble())).append(" ~ ").append(fmt(r.path("max").asDouble()))
                    .append(" | ").append(r.path("unitPricePerMd").isNull() ? "[단가 입력]" : r.path("unitPricePerMd").asText())
                    .append(" | [담당자 확정] |\n");
        }
        JsonNode prec = s.effort.path("precedents");
        md.append("\n**유사 과거 CR 실적** (근거 수준 PRECEDENT — 하네스가 지식 문서에서 자동 검색, 참고값)\n\n");
        if (prec.path("n").asInt() == 0) {
            md.append("- 유사 과거 CR 없음 — 실적 비교 불가\n");
        } else {
            md.append("| 과거 CR | 실적 MD | 사후 위험도 | 반영 후 결함 | 근거 |\n|---|---|---|---|---|\n");
            for (JsonNode p : prec.path("items")) {
                md.append("| ").append(p.path("docId").asText()).append(' ').append(cell(p.path("title").asText())).append(" | ")
                        .append(p.path("actualMd").isNull() ? BLANK : fmt(p.path("actualMd").asDouble())).append(" | ")
                        .append(RiskCalculator.label(p.path("risk").asText())).append(" | ")
                        .append(p.path("defectsAfter").isNull() ? BLANK : p.path("defectsAfter").asInt() + "건").append(" | `")
                        .append(p.path("evidence").asText()).append("` |\n");
            }
            md.append("\n- ").append(prec.path("note").asText()).append('\n');
            for (JsonNode p : prec.path("items")) {
                if (p.has("lesson")) {
                    md.append("- 회고 ").append(p.path("docId").asText()).append(": ").append(p.path("lesson").asText())
                            .append(" (`").append(p.path("lessonEvidence").asText()).append("`)\n");
                }
            }
        }
        if (s.effort.path("externalCosts").size() > 0 || s.effort.has("offHours")) {
            md.append("\n**공수 외 비용** (금액은 비워 둠 — 담당자 확인)\n\n");
            for (JsonNode c : s.effort.path("externalCosts")) {
                md.append("- ").append(c.asText()).append(" — ").append(BLANK).append('\n');
            }
            if (s.effort.has("offHours")) {
                md.append("- ").append(s.effort.path("offHours").path("note").asText()).append('\n');
            }
        }
        md.append("\n비용 근거\n\n");
        for (JsonNode b : s.effort.path("basis")) {
            md.append("- ").append(b.asText()).append('\n');
        }
        JsonNode to = s.effort.path("tradeoff");
        if (to.path("applicable").asBoolean(false)) {
            md.append(to.path("primary").asBoolean() ? "\n**정액 계약 — 범위 조정안** (하네스 계산 " : "\n**정액 계약일 때 — 범위 조정안** (하네스 계산 ")
                    .append(to.path("rule").asText())
                    .append(to.path("primary").asBoolean() ? ", 이 사업의 계약 방식" : ", 참고").append(")\n\n");
            md.append("- ").append(to.path("headline").asText()).append('\n');
            if (to.path("plan").size() > 0) {
                md.append("\n| 빼거나 미룰 기능 | 분류 | 우선순위 | MD | 비고 |\n|---|---|---|---|---|\n");
                for (JsonNode x : to.path("plan")) {
                    md.append("| ").append(x.path("id").asText()).append(' ').append(cell(x.path("name").asText())).append(" | ")
                            .append(x.path("category").asText()).append(" | ").append(x.path("priority").asText()).append(" | ")
                            .append(fmt(x.path("md").asDouble())).append(" | ").append(cell(x.path("cascade").asText(""))).append(" |\n");
                }
            }
            for (JsonNode b : to.path("basis")) {
                md.append("- ").append(b.asText()).append('\n');
            }
            if (to.path("approvalRequired").asBoolean(false)) {
                md.append("\n**확정까지 거칠 승인 절차** (이 조정안은 제안)\n\n");
                for (JsonNode a : to.path("approval")) {
                    md.append("- ").append(a.asText()).append('\n');
                }
            }
        }
        md.append('\n');
        scheduleSection(md, s);

        md.append("## 7. 개선 방향 (참고 의견)\n\n");
        if (s.improve == null || s.improve.path("suggestions").size() == 0) {
            md.append("- 없음\n");
        } else {
            for (JsonNode g : s.improve.path("suggestions")) {
                md.append("- **").append(g.path("title").asText()).append("** — ").append(g.path("detail").asText()).append('\n');
            }
        }
        md.append('\n');
        knowledgeRefs(md, s.improve);

        md.append("## 8. 정합성 점검\n\n");
        md.append("- 빈칸([확인 필요]): ").append(s.coherence.path("blanks").asInt()).append("건\n");
        if (s.coherence.path("warnings").size() == 0) {
            md.append("- 단계 간 모순: 없음\n");
        } else {
            for (JsonNode w : s.coherence.path("warnings")) {
                md.append("- ⚠ ").append(w.path("code").asText()).append(" ").append(w.path("message").asText()).append('\n');
            }
        }
        md.append('\n');

        md.append("## 9. 확인 필요 사항\n\n");
        List<String> qs = Json.strings(s.intent, "questions");
        if (qs.isEmpty()) {
            md.append("- 없음\n");
        } else {
            // 제출한 문장에 이미 [확인 필요] 가 붙어 있으면 두 번 찍지 않는다
            qs.forEach(q -> md.append("- ").append(BLANK).append(' ').append(q.replace(BLANK, "").replaceAll("\\s+", " ").trim()).append('\n'));
        }
        md.append('\n');

        md.append("## 부록. 하네스 기록\n\n");
        md.append("- 세션: `").append(s.id).append("`\n");
        md.append("- 제출 ").append(s.submissions).append("회, 거부 ").append(s.totalRejections()).append("회 ")
                .append(s.rejections.isEmpty() ? "" : s.rejections.toString()).append('\n');
        md.append("- 단계: ").append(String.join(" → ", s.completedPhases))
                .append(s.completedPhases.contains("REPORT") ? "" : " → REPORT").append('\n');
        md.append("- 결정 기록: `work/decisions.tsv`, 분석 저널: `").append(s.journalPath == null ? "" : s.journalPath).append("`\n");
        return md.toString();
    }

    /** 에이전트가 인용한 지식 문서 — KNOWLEDGE_QUOTE 게이트로 원문 일치가 확인된 것만 들어온다. */
    private static void knowledgeRefs(StringBuilder md, JsonNode payload) {
        if (payload == null || payload.path("knowledgeRefs").size() == 0) {
            return;
        }
        md.append("참고한 지식 문서 (PRECEDENT, 원문 일치 확인됨)\n\n");
        for (JsonNode r : payload.path("knowledgeRefs")) {
            md.append("> **").append(Json.text(r, "docId")).append("** ").append(Json.text(r, "quote")).append(" — `")
                    .append(Json.text(r, "evidence")).append('`');
            if (Json.text(r, "use") != null) {
                md.append(" · ").append(Json.text(r, "use"));
            }
            md.append("\n\n");
        }
    }

    private static void row(StringBuilder md, String k, String v) {
        md.append("| ").append(k).append(" | ").append(cell(v)).append(" |\n");
    }

    private static String v(JsonNode n, String f) {
        String s = Json.text(n, f);
        return s == null || s.isBlank() ? BLANK : s;
    }

    private static String orBlank(String s) {
        return s == null || s.isBlank() ? BLANK : s;
    }

    private static String cell(String s) {
        return s == null || s.isBlank() ? BLANK : s.replace("|", "\\|").replace("\n", " ");
    }

    private static String list(JsonNode arr) {
        if (arr == null || arr.size() == 0) {
            return "-";
        }
        StringBuilder sb = new StringBuilder();
        arr.forEach(x -> sb.append(sb.length() == 0 ? "" : ", ").append(x.asText()));
        return sb.toString();
    }

    private static String fmt(double d) {
        return String.format("%.2f", d);
    }

    /** 2-2. 운영 환경 영향 — 서버별 작업 방식·서비스 중단 (인프라·보안 CR). */
    private static void infraSection(StringBuilder md, Session s) {
        JsonNode inf = s.infra;
        if (inf == null || !inf.path("isInfra").asBoolean(false)) {
            return;
        }
        md.append("### 운영 환경 영향 (하네스 계산 — 구성 목록의 이중화 정보 기준)\n\n");
        md.append("- 서비스 중단: **").append(inf.path("downtime").path("required").asBoolean(false) ? "필요" : "없음").append("** — ")
                .append(inf.path("downtime").path("note").asText()).append('\n');
        md.append("- 작업 서버: ").append(inf.path("servers").size()).append("대 (운영 ").append(inf.path("prodServers").asInt())
                .append(" · 개발·검증 ").append(inf.path("otherServers").asInt()).append(")")
                .append(inf.path("appCoupled").asBoolean(false) ? " · 앱 결합 구성요소 → 앱 재빌드·회귀 시험 필요" : "").append('\n');
        if (inf.path("eosPassed").size() > 0) {
            md.append("- 지원 종료(EOS) 지난 구성요소: ").append(String.join(", ", Json.strings(inf, "eosPassed"))).append('\n');
        }
        if (inf.path("servers").size() > 0) {
            md.append("\n| 서버 | 환경 | 역할 | 작업 | 바뀌는 구성요소 | 작업 방식 | 중단(분) |\n|---|---|---|---|---|---|---|\n");
            for (JsonNode x : inf.path("servers")) {
                md.append("| `").append(x.path("id").asText()).append("`").append(x.path("isNew").asBoolean(false) ? " (신규)" : "")
                        .append(" | ").append(x.path("env").asText()).append(" | ").append(x.path("role").asText()).append(" | ")
                        .append(x.path("actionLabel").asText()).append(" | ").append(list(x.path("changed"))).append(" | ")
                        .append(cell(x.path("method").asText())).append(" | ").append(x.path("downtimeMinutes").asInt()).append(" |\n");
            }
        }
        if (inf.path("network").size() > 0) {
            md.append("\n| 방화벽 정책 | 환경 | 용도 | 변경 |\n|---|---|---|---|\n");
            for (JsonNode n : inf.path("network")) {
                md.append("| `").append(n.path("id").asText()).append("`").append(n.path("isNew").asBoolean(false) ? " (신규)" : "")
                        .append(" | ").append(n.path("env").asText()).append(" | ").append(cell(n.path("purpose").asText())).append(" | ")
                        .append(cell(n.path("change").asText())).append(" |\n");
            }
        }
        md.append('\n');
    }

    /** 6-2. 작업 일정 — 단계별 날짜와 운영 반영일, 희망 완료일 대비. */
    private static void scheduleSection(StringBuilder md, Session s) {
        JsonNode sc = s.schedule;
        if (sc == null || !sc.has("steps")) {
            return;
        }
        md.append("### 작업 일정 (기간)\n\n");
        md.append("- 방식: ").append(sc.path("mode").asText()).append('\n');
        md.append("- 운영 반영 예정: **").append(sc.path("releaseMin").asText())
                .append(sc.path("releaseMin").asText().equals(sc.path("releaseMax").asText()) ? "" : " ~ " + sc.path("releaseMax").asText())
                .append("** · 안정화까지 ").append(sc.path("completionMin").asText()).append(" ~ ").append(sc.path("completionMax").asText())
                .append(" (달력 ").append(sc.path("calendarDaysMin").asInt()).append("~").append(sc.path("calendarDaysMax").asInt()).append("일)\n");
        md.append("- 희망 완료일 대비: **").append(switch (sc.path("status").asText()) {
            case "OK" -> "가능";
            case "TIGHT" -> "빠듯함";
            case "LATE" -> "어려움";
            default -> "희망일 없음";
        }).append("** — ").append(sc.path("note").asText()).append('\n');
        if (sc.path("freezeMoved").asBoolean(false)) {
            md.append("- ").append(sc.path("freezeNote").asText()).append('\n');
        }
        md.append("\n| 단계 | 빠르면 | 늦으면 | 비고 |\n|---|---|---|---|\n");
        for (JsonNode st : sc.path("steps")) {
            md.append("| ").append(st.path("name").asText()).append(" | ").append(range(st.path("fromMin").asText(), st.path("toMin").asText()))
                    .append(" | ").append(range(st.path("fromMax").asText(), st.path("toMax").asText())).append(" | ")
                    .append(cell(st.path("note").asText())).append(" |\n");
        }
        md.append("\n일정 근거\n\n");
        for (JsonNode b : sc.path("basis")) {
            md.append("- ").append(b.asText()).append('\n');
        }
        if (s.context != null && s.context.path("procedures").size() > 0) {
            md.append("\n적용 절차·표준\n\n");
            for (JsonNode p : s.context.path("procedures")) {
                md.append("- ").append(p.path("docId").asText()).append(' ').append(p.path("title").asText()).append(" — ")
                        .append(p.path("use").asText()).append(" (`").append(p.path("evidence").asText()).append("`)\n");
            }
        }
        md.append('\n');
    }

    private static String range(String a, String b) {
        return a.equals(b) ? a.substring(5) : a.substring(5) + " ~ " + b.substring(5);
    }

    /** 2-3. 현장 문서 연결 — 취약점 공지 대조, 외부 연계·배치, 같은 곳 과거 장애. */
    private static void contextSection(StringBuilder md, Session s) {
        JsonNode c = s.context;
        if (c == null || c.path("advisories").size() + c.path("interfaces").size() + c.path("batches").size() + c.path("incidents").size() == 0) {
            return;
        }
        md.append("### 현장 문서 연결 (하네스 — 인터페이스 정의서·배치 목록·장애 이력·취약점 공지)\n\n");
        if (c.path("advisories").size() > 0) {
            md.append("| 취약점 공지 | 구성요소 | 영향 버전 | 운영 설치 | 해결 버전 | 판정 |\n|---|---|---|---|---|---|\n");
            for (JsonNode a : c.path("advisories")) {
                md.append("| ").append(a.path("docId").asText("—")).append(a.has("cve") ? " " + a.path("cve").asText() : "").append(" | ")
                        .append(a.path("component").asText("—")).append(" | ").append(a.path("affected").asText("—")).append(" | ")
                        .append(a.path("installed").asText("—")).append(" | ").append(a.path("fixedIn").asText("—")).append(" | ")
                        .append(cell(a.path("verdictLabel").asText())).append(" |\n");
            }
            md.append('\n');
        }
        if (c.path("interfaces").size() + c.path("batches").size() > 0) {
            md.append("| 연계·배치 | 이름 | 상대·주기 | 겹치는 이유 |\n|---|---|---|---|\n");
            for (JsonNode f : c.path("interfaces")) {
                md.append("| `").append(f.path("id").asText()).append("`").append(f.path("direct").asBoolean(false) ? " (상대 시험)" : "").append(" | ")
                        .append(f.path("name").asText()).append(" | ").append(cell(f.path("partner").asText() + " · " + f.path("method").asText()))
                        .append(" | ").append(cell(f.path("why").asText())).append(" |\n");
            }
            for (JsonNode b : c.path("batches")) {
                md.append("| `").append(b.path("id").asText()).append("` | ").append(b.path("name").asText()).append(" | ")
                        .append(cell(b.path("cycle").asText())).append(" | ").append(cell(b.path("why").asText())).append(" |\n");
            }
            md.append('\n');
        }
        if (c.path("incidents").size() > 0) {
            md.append("**같은 곳에서 난 과거 장애** (").append(c.path("incidentTotal").asInt(c.path("incidents").size())).append("건)\n\n");
            for (JsonNode i : c.path("incidents")) {
                md.append("- ").append(i.path("docId").asText()).append(' ').append(i.path("title").asText()).append(" — ")
                        .append(i.path("severity").asInt()).append("등급, ").append(i.path("occurred").asText()).append(", 겹침 ")
                        .append(String.join(", ", Json.strings(i, "overlap")));
                if (i.has("lesson")) {
                    md.append(" · 재발 방지: ").append(i.path("lesson").asText()).append(" (`").append(i.path("evidence").asText()).append("`)");
                }
                md.append('\n');
            }
            md.append('\n');
        }
    }
}
