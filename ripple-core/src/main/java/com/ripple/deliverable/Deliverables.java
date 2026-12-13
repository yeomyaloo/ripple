package com.ripple.deliverable;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.Session;
import com.ripple.index.ArtifactIndex;
import com.ripple.spec.Spec;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 분석이 끝난 세션에서 프로젝트 산출물 초안을 만든다 — CR 요구사항 정의서, 전환계획서, 테스트 시나리오.
 *
 * 원칙 (분석서·고객 보고서와 같다)
 *  - 세션에 있는 값만 옮긴다. AI 를 다시 부르지 않고, 문장을 지어내지 않는다. 같은 세션이면 같은 문서가 나온다.
 *  - 분석으로 알 수 없는 칸(변경 후 요구사항 문장, 담당자, 되돌리기 방법 등)은 [확인 필요] 로 남기고 개수를 센다.
 *  - 실제로 해 봐야 아는 칸(시험 결과, 반영 결과)은 [수행 후 기재] 로 남긴다.
 *  - 담당자 검토(review)가 있으면 사람이 확정한 판정을 우선한다.
 */
public final class Deliverables {
    public static final String REQUIREMENTS = "requirements";
    public static final String DESIGN = "design";
    public static final String CUTOVER = "cutover";
    public static final String TEST = "test";
    /** 시험 결과를 올린 뒤에만 만들 수 있다 */
    public static final String TEST_RESULT = "testResult";
    /** 종류 → 한글 이름 (파일 이름·화면 표시) */
    public static final Map<String, String> TYPES = typeNames();

    private static Map<String, String> typeNames() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(REQUIREMENTS, "CR 요구사항 정의서");
        m.put(DESIGN, "분석설계서");
        m.put(CUTOVER, "전환계획서");
        m.put(TEST, "테스트 시나리오");
        ProjectDocs.names(m);
        return m;
    }

    static final Map<String, String> KIND = Map.of(
            "SCREEN", "화면", "SOURCE", "프로그램", "SQL", "SQL", "TABLE", "테이블", "CODE", "공통코드",
            "SERVER", "서버", "COMPONENT", "인프라 구성요소", "NETWORK", "방화벽 정책");
    static final Map<String, String> SCOPE = Map.of("IN_SCOPE", "범위 내", "CHANGE", "변경", "NEW", "신규");

    private final Spec spec;
    final ArtifactIndex index;
    /** 올려 둔 시험 결과·캡처 (없으면 결과서를 만들 수 없다) */
    private final EvidenceStore evidence;

    public Deliverables(Spec spec, ArtifactIndex index) {
        this(spec, index, null);
    }

    public Deliverables(Spec spec, ArtifactIndex index, EvidenceStore evidence) {
        this.spec = spec;
        this.index = index;
        this.evidence = evidence;
    }

    /** 올려 둔 설계 내용 (없으면 분석설계서의 설계 칸이 [확인 필요] 로 남는다) */
    DesignStore designs;
    /** 작업 폴더 — 화면 시험 기록(work/screen-test/<분석 번호>/run)을 읽는다. 없으면 시험 기록 없이 만든다 */
    private java.nio.file.Path workDir;

    public Deliverables designs(DesignStore designs) {
        this.designs = designs;
        this.workDir = designs == null ? null : designs.workDir;
        return this;
    }

    /** 검사를 통과한 화면 시험 기록. 검사에 걸리면 기록은 싣지 않고 사유만 돌려준다. */
    record Cases(List<JsonNode> list, List<String> errors) {
    }

    Cases cases(Session s) {
        if (workDir == null || s.id == null || s.id.isBlank()) {
            return new Cases(List.of(), List.of());
        }
        java.nio.file.Path run = workDir.resolve("screen-test").resolve(s.id).resolve("run");
        if (!java.nio.file.Files.isDirectory(run.resolve("cases"))) {
            return new Cases(List.of(), List.of());
        }
        List<String> errors = new ArrayList<>();
        List<JsonNode> list = TestRunFiller.loadCases(run, TestScript.ids(s), errors);
        return errors.isEmpty() ? new Cases(list, List.of()) : new Cases(List.of(), errors);
    }

    /** 양식 설정 — 따로 주지 않으면 저장소 최상위의 deliverables.yaml */
    private Layout layout;

    public Deliverables layout(Layout layout) {
        this.layout = layout;
        return this;
    }

    private Layout layout() {
        return layout != null ? layout : Layout.load(spec.root);
    }

    /** 종류 이름 (결과서 포함) */
    public static String nameOf(String type) {
        return TEST_RESULT.equals(type) ? "테스트 결과서" : TYPES.get(type);
    }

    /** 이 분석에서 지금 만들 수 있는 산출물 — 결과서는 시험 결과를 올렸을 때만. */
    public List<String> available(Session s) {
        List<String> out = new ArrayList<>(TYPES.keySet());
        if (evidence != null && evidence.has(s.id)) {
            out.add(TEST_RESULT);
        }
        return out;
    }

    /** 산출물 하나를 만들고 양식 설정(있으면)을 입힌다. */
    public Doc build(Session s, String type) {
        if (!s.isComplete()) {
            throw new IllegalStateException("분석이 끝난 세션만 산출물을 만들 수 있습니다 (현재 " + s.phase + ")");
        }
        Doc d = raw(s, type);
        layout().apply(d);
        // 양식을 입힌 뒤에 세야 빠진 구역·열의 칸이 수에 들어가지 않는다
        // 표시 글자를 그대로 적으면 이 줄도 수에 들어가므로 대괄호 없이 적는다
        int toFill = d.countTbd();
        int afterWork = d.countAfter();
        d.meta("사람이 채울 칸", toFill + "칸 (확인 필요 표시)" + (afterWork > 0 ? " · 작업 뒤 적을 칸 " + afterWork + "칸 (수행 후 기재 표시)" : ""));
        return d;
    }

    /**
     * 빈 분석으로 만든 문서 뼈대 — 그 산출물에 어떤 구역·표·열이 있는지 알려 준다 (양식 파일과 잇거나 양식 예시를 적을 때).
     * 값은 없고 모양만 있다. 양식 설정은 입히지 않는다.
     */
    public Doc skeleton(String type) {
        Session s = new Session();
        s.id = "";
        s.crId = "";
        s.specHash = "";
        s.phase = "DONE";
        s.cr = Json.obj();
        s.intent = Json.obj();
        s.trace = Json.obj();
        s.scope = Json.obj();
        s.artifacts = Json.obj();
        s.risk = Json.obj();
        s.effort = Json.obj();
        return raw(s, type);
    }

    /** 파일 이름 — CR-001_전환계획서_초안.xlsx */
    public static String fileName(Session s, String type, String format) {
        String status = s.review == null ? "DRAFT" : s.review.path("status").asText("DRAFT");
        String st = switch (status) {
            case "APPROVED" -> "확정";
            case "REJECTED" -> "반려";
            default -> "초안";
        };
        return s.crId + "_" + nameOf(type).replace(" ", "") + "_" + st + "." + format;
    }

    Doc raw(Session s, String type) {
        Doc more = ProjectDocs.build(this, s, type);
        if (more != null) {
            return more;
        }
        return switch (type) {
            case REQUIREMENTS -> requirements(s);
            case DESIGN -> design(s);
            case CUTOVER -> cutover(s);
            case TEST -> test(s);
            case TEST_RESULT -> testResult(s);
            default -> throw new IllegalArgumentException("모르는 산출물: " + type + " (가능: " + String.join(", ", TYPES.keySet()) + ", " + TEST_RESULT + ")");
        };
    }

    // ---------------------------------------------------------------- 공통

    Doc cover(Session s, String type) {
        JsonNode rv = review(s);
        String status = rv.path("status").asText("DRAFT");
        Doc d = new Doc(type, nameOf(type));
        d.subject = (s.crId + " " + tx(s.cr, "title")).strip();
        d.meta("프로젝트", Yaml.str(spec.project, "name"));
        d.meta("변경요청 번호", s.crId);
        d.meta("제목", tx(s.cr, "title"));
        d.meta("요청 부서 · 요청자", join(" · ", tx(s.cr, "department"), tx(s.cr, "requester")));
        d.meta("요청일", tx(s.cr, "requestDate"));
        d.meta("희망 완료일", tx(s.cr, "desiredDate"));
        d.meta("문서 상태", switch (status) {
            case "APPROVED" -> "확정 (담당자 승인 " + rv.path("reviewer").asText("") + " " + rv.path("at").asText("") + ")";
            case "REJECTED" -> "반려";
            default -> "초안 — 담당자 승인 전";
        });
        d.meta("작성 근거", "리플 영향도 분석 결과에서 자동 작성 (분석 번호 " + s.id + ", 규칙 지문 " + s.specHash + ")");
        return d;
    }

    private static JsonNode review(Session s) {
        return s.review == null ? Json.obj() : s.review;
    }

    static String scopeDecision(Session s) {
        return review(s).path("scopeDecision").asText(tx(s.scope, "decision"));
    }

    static String join(String sep, String... parts) {
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            if (p != null && !p.isBlank()) {
                out.add(p);
            }
        }
        return String.join(sep, out);
    }

    private static boolean isInfra(Session s) {
        return s.infra != null && s.infra.path("isInfra").asBoolean(false);
    }

    private String screenName(String id) {
        ArtifactIndex.Screen sc = index.screens.get(id);
        return sc == null ? "" : sc.name();
    }

    /** 요청이 바꾸려는 것 — 의도 해석 단계의 값만 모은다. */
    static String gist(Session s) {
        List<String> parts = new ArrayList<>();
        List<String> nv = Json.strings(s.intent, "newValues");
        if (!nv.isEmpty()) {
            String set = tx(s.intent, "valueSet");
            parts.add("값 추가: " + String.join(", ", nv) + (set.isBlank() ? "" : " (" + set + ")"));
        }
        String pc = textOf(s.intent.path("policyConstant"));
        String pv = textOf(s.intent.path("newPolicyValue"));
        if (!pc.isBlank() || !pv.isBlank()) {
            parts.add("정책값 변경: " + (pc.isBlank() ? Doc.TBD : pc) + " → " + (pv.isBlank() ? Doc.TBD : pv));
        }
        String tv = tx(s.intent, "targetVersion");
        if (!tv.isBlank()) {
            parts.add("목표 버전: " + tv);
        }
        List<String> ext = Json.strings(s.intent, "externalSystems");
        if (!ext.isEmpty()) {
            parts.add("외부 연계: " + String.join(", ", ext));
        }
        parts.add("변경 유형: " + String.join(", ", Json.strings(s.intent, "changeTypes")));
        return String.join("\n", parts);
    }

    /** 없는 값은 빈 글자로 — Json.text 는 값이 없으면 null 을 준다. */
    static String tx(JsonNode n, String field) {
        String v = n == null ? null : Json.text(n, field);
        return v == null ? "" : v;
    }

    /** 범위 판정의 바꾼 문장(boundary.rewrite) — 그 원문(before)이 이 요구사항의 기준선 문장일 때만. 담당자가 판정을 바꿨으면 쓰지 않는다. */
    private static String proposal(Session s, ArtifactIndex.Requirement r) {
        JsonNode rw = s.scope.path("boundary").path("rewrite");
        String before = rw.path("before").asText("").strip();
        String after = rw.path("after").asText("").strip();
        boolean aiDecision = scopeDecision(s).equals(tx(s.scope, "decision"));
        if (r == null || before.isEmpty() || after.isEmpty() || !aiDecision || !r.text().strip().equals(before)) {
            return "";
        }
        return "제안(AI): " + after + "\n고객 합의 후 확정 ";
    }

    private static String textOf(JsonNode n) {
        return n == null || n.isNull() || n.isMissingNode() ? "" : n.isValueNode() ? n.asText() : Json.compact(n);
    }

    // ---------------------------------------------------------------- CR 요구사항 정의서

    private Doc requirements(Session s) {
        Doc d = cover(s, REQUIREMENTS);
        JsonNode rv = review(s);
        String ai = tx(s.scope, "decision");
        String decision = scopeDecision(s);

        Doc.Section ov = d.section("overview", "1. 변경 요청 개요");
        ov.table("request", "요청 내용").columns("item", "항목", "content", "내용")
                .row("요청 내용", tx(s.cr, "content"))
                .row("요청 사유", tx(s.cr, "reason"))
                .row("긴급도", tx(s.cr, "urgency"))
                .row("변경 요지 (의도 해석)", gist(s));
        ov.table("decision", "범위 판정").columns("item", "항목", "content", "내용")
                .row("판정", SCOPE.getOrDefault(decision, decision)
                        + (decision.equals(ai) ? "" : " (담당자 수정 — 분석 결과는 " + SCOPE.getOrDefault(ai, ai) + ")"))
                .row("판정 사유", decision.equals(ai) ? tx(s.scope, "rationale") : rv.path("scopeReason").asText(""));

        Doc.Section ch = d.section("changes", "2. 요구사항 변경 내역");
        Doc.Table t = ch.table("changes", "").columns("seq", "번호", "reqId", "요구사항 ID", "reqName", "요구사항명", "kind", "구분",
                "current", "현행 (기준선 원문)", "request", "변경 요청 요지", "after", "변경 후 요구사항", "note", "비고");
        Set<String> ids = new LinkedHashSet<>(Json.strings(s.scope, "requirementIds"));
        ids.addAll(Json.strings(s.artifacts, "requirements"));
        Set<String> quoted = new LinkedHashSet<>();
        s.scope.path("quotes").forEach(q -> quoted.add(tx(q, "requirementId")));
        int no = 1;
        for (String id : ids) {
            ArtifactIndex.Requirement r = index.requirements.get(id);
            String kind = switch (decision) {
                case "CHANGE" -> "변경";
                case "IN_SCOPE" -> "유지 (기준선대로 조치)";
                default -> "관련 (참고)";
            };
            String after = switch (decision) {
                // 고객과 합의할 문장 — 리플은 지어내지 않는다. 범위 판정 때 AI 가 낸 바꾼 문장이 이 요구사항의 것이면 '제안'으로만 보인다
                case "CHANGE" -> proposal(s, r) + Doc.TBD;
                default -> "변경 없음";
            };
            t.row(String.valueOf(no++), id, r == null ? "" : r.name(), kind, r == null ? "" : r.text(), gist(s), after,
                    quoted.contains(id) ? "판정 근거로 인용" : "영향 범위에서 연결");
        }
        if ("NEW".equals(decision)) {
            t.row(String.valueOf(no), Doc.TBD, tx(s.cr, "title"), "신규", "기준선에 없음", tx(s.cr, "content"), Doc.TBD,
                    "요구사항 ID 를 새로 부여");
        }
        t.empty("관련 요구사항이 없습니다");
        if ("CHANGE".equals(decision) || "NEW".equals(decision)) {
            ch.text("'변경 후 요구사항' 문장은 고객과 합의해 확정합니다. 리플은 문장을 지어내지 않습니다. '제안(AI)'은 범위 판정 때 AI 가 낸 문장을 그대로 옮긴 것입니다.");
        }

        Doc.Section ba = d.section("basis", "3. 판정 근거");
        Doc.Table q = ba.table("quotes", "요구사항 기준선 인용").columns("reqId", "요구사항 ID", "quote", "인용 원문", "match", "원문 대조");
        for (JsonNode x : s.scope.path("quotes")) {
            ArtifactIndex.Requirement r = index.requirements.get(tx(x, "requirementId"));
            String text = tx(x, "text");
            q.row(tx(x, "requirementId"), text,
                    r != null && r.text().contains(text) ? "기준선 원문과 일치" : "기준선에서 찾지 못함 — 확인하세요");
        }
        q.empty("NEW".equals(decision) ? "기준선에 해당 요구사항이 없어 인용이 없습니다" : "인용 없음");
        Doc.Table k = ba.table("knowledge", "계약·회의록 인용").columns("doc", "문서", "quote", "인용 원문", "use", "쓰임", "evidence", "출처");
        for (JsonNode x : s.scope.path("knowledgeRefs")) {
            k.row(tx(x, "docId"), tx(x, "quote"), tx(x, "use"), tx(x, "evidence"));
        }

        Doc.Section qs = d.section("questions", "4. 확인 요청 사항");
        Doc.Table qt = qs.table("questions", "").columns("seq", "번호", "question", "확인할 내용", "answer", "답변");
        int qn = 1;
        for (String question : Json.strings(s.intent, "questions")) {
            qt.row(String.valueOf(qn++), question, rv.path("answers").path(question).asText(""));
        }
        qt.empty("확인 요청 사항 없음");

        Doc.Section li = d.section("linked", "5. 함께 고칠 산출물");
        Doc.Table sc = li.table("screens", "화면설계서").columns("id", "화면 ID", "name", "화면명");
        for (String id : Json.strings(s.artifacts, "screens")) {
            sc.row(id, screenName(id));
        }
        Doc.Table tc = li.table("tcs", "테스트케이스 (수정 대상)").columns("id", "TC ID", "name", "TC 명", "reqId", "요구사항 ID");
        for (String id : Json.strings(s.artifacts, "tcs")) {
            ArtifactIndex.TestCase c = index.testCases.get(id);
            tc.row(id, c == null ? "" : c.name(), c == null ? "" : c.requirementId());
        }
        Doc.Table od = li.table("infraDocs", "운영 문서").columns("name", "문서");
        for (String name : Json.strings(s.artifacts, "infraDocs")) {
            od.row(name);
        }
        return d;
    }

    // ---------------------------------------------------------------- 분석설계서

    /**
     * 분석설계서 — 변경 대상마다 근거·현행 코드·변경 요지·설계를 적는다.
     * 현행 코드는 근거 줄 주변을 소스에서 그대로 읽어 온 것이고, 설계(지금 동작 → 바꿀 내용)는 올려 둔 것만 넣는다.
     */
    private Doc design(Session s) {
        Doc d = cover(s, DESIGN);
        Map<String, JsonNode> notes = designs == null ? Map.of() : designs.load(s.id);
        JsonNode impacts = s.trace.path("impacts");
        String decision = scopeDecision(s);

        Doc.Section ov = d.section("overview", "1. 개요");
        ov.table("summary", "").columns("item", "항목", "content", "내용")
                .row("요청 내용", tx(s.cr, "content"))
                .row("범위 판정", SCOPE.getOrDefault(decision, decision))
                .row("위험도", s.risk.path("level").asText("") + (s.risk.has("score") ? " (" + s.risk.path("score").asInt() + "점)" : ""))
                .row("참고 공수", s.effort.has("min") ? s.effort.path("min").asText() + " ~ " + s.effort.path("max").asText() + " MD" : "")
                .row("변경 대상", impacts.size() + "곳 (설계 작성 " + countDesigned(impacts, notes) + "곳)");

        Doc.Section tg = d.section("targets", "2. 변경 대상 목록");
        Doc.Table tt = tg.table("targets", "").columns("seq", "번호", "kind", "구분", "target", "대상", "change", "변경 내용",
                "evidence", "근거", "level", "근거 수준", "isNew", "신규", "test", "단위 시험");
        int n = 1;
        for (JsonNode im : impacts) {
            String kind = tx(im, "kind");
            String level = s.evidenceLevels == null ? "" : s.evidenceLevels.path(com.ripple.engine.Gates.key(im)).asText("");
            tt.row(designId(n), KIND.getOrDefault(kind, kind), tx(im, "target"), tx(im, "change"), blankDash(tx(im, "evidence")),
                    blankDash(level), im.path("newItem").asBoolean(false) ? "신규" : "기존", TestScript.unitId(n));
            n++;
        }
        tt.empty("변경 대상 없음");

        Doc.Section dt = d.section("detail", "3. 대상별 설계");
        dt.text("'현행 코드'는 근거 줄(▶) 주변을 소스에서 그대로 읽어 온 것입니다. '설계'는 올린 내용만 싣고, 올리지 않은 대상은 비워 둡니다. 리플은 설계를 지어내지 않습니다.");
        n = 1;
        for (JsonNode im : impacts) {
            String kind = tx(im, "kind");
            String target = tx(im, "target");
            JsonNode note = notes.get(target);
            Doc.Table t = dt.table("detail" + String.format("%02d", n), designId(n) + " " + KIND.getOrDefault(kind, kind) + " — " + target)
                    .columns("item", "항목", "content", "내용");
            t.row("변경 내용 (분석)", tx(im, "change"));
            String code = im.path("newItem").asBoolean(false) ? "새로 만드는 대상 — 현행 없음" : DesignStore.excerpt(spec, kind, tx(im, "evidence"));
            t.row("현행 코드 (" + blankDash(tx(im, "evidence")) + ")", code.isBlank() ? "근거 줄을 읽지 못했습니다 " + Doc.TBD : code);
            if ("SCREEN".equals(kind)) {
                ArtifactIndex.Screen sc = index.screens.get(target);
                if (sc != null) {
                    t.row("화면", sc.name() + " · 주소 " + sc.url() + " · 템플릿 " + sc.template() + "\n주요 항목: " + sc.items());
                }
            }
            if ("TABLE".equals(kind) && index.tables.containsKey(target)) {
                t.row("현행 컬럼", String.join(", ", index.tables.get(target)));
            }
            t.row("지금 동작", note == null ? Doc.TBD : blankDash(note.path("asIs").asText("")));
            t.row("바꿀 내용 (설계)", note == null ? Doc.TBD : note.path("toBe").asText());
            if (note != null) {
                t.row("설계 근거", note.path("refs").size() == 0 ? "—" : String.join("\n", Json.strings(note, "refs")));
                t.row("설계 작성", join(" · ", note.path("by").asText(""), note.path("at").asText("")));
            }
            t.row("확인할 시험", TestScript.unitId(n));
            n++;
        }

        Doc.Section ex = d.section("excluded", "4. 살펴봤지만 고치지 않는 곳");
        ex.text("영향 추적에서 후보였지만 고치지 않기로 한 곳과 사유입니다. 설계 검토 때 이 판단이 맞는지 함께 봅니다.");
        Doc.Table et = ex.table("excluded", "").columns("target", "대상", "reason", "고치지 않는 사유");
        for (JsonNode x : s.trace.path("excluded")) {
            et.row(tx(x, "target"), tx(x, "reason"));
        }
        et.empty("제외한 곳 없음");

        Doc.Section ar = d.section("artifacts", "5. 함께 고칠 산출물");
        Doc.Table rq = ar.table("requirements", "요구사항").columns("id", "요구사항 ID", "name", "요구사항명", "text", "기준선 원문");
        for (String id : Json.strings(s.artifacts, "requirements")) {
            ArtifactIndex.Requirement r = index.requirements.get(id);
            rq.row(id, r == null ? "" : r.name(), r == null ? "" : r.text());
        }
        Doc.Table scr = ar.table("screens", "화면설계서").columns("id", "화면 ID", "name", "화면명", "url", "주소", "items", "주요 항목");
        for (String id : Json.strings(s.artifacts, "screens")) {
            ArtifactIndex.Screen sc = index.screens.get(id);
            scr.row(id, sc == null ? "" : sc.name(), sc == null ? "" : sc.url(), sc == null ? "" : sc.items());
        }
        Doc.Table tc = ar.table("tcs", "테스트케이스 (수정 대상)").columns("id", "TC ID", "name", "TC 명");
        for (String id : Json.strings(s.artifacts, "tcs")) {
            ArtifactIndex.TestCase c = index.testCases.get(id);
            tc.row(id, c == null ? "" : c.name());
        }

        Doc.Section rk = d.section("risks", "6. 설계할 때 볼 것");
        Doc.Table im2 = rk.table("improve", "개선 의견 (참고)").columns("title", "제목", "detail", "내용");
        for (JsonNode g : s.improve == null ? Json.arr() : s.improve.path("suggestions")) {
            im2.row(g.path("title").asText(), g.path("detail").asText());
        }
        Doc.Table wr = rk.table("warnings", "정합성 경고").columns("code", "코드", "message", "내용");
        for (JsonNode w : s.coherence == null ? Json.arr() : s.coherence.path("warnings")) {
            wr.row(w.path("code").asText(), w.path("message").asText());
        }
        Doc.Table qs = rk.table("questions", "확인 요청 사항").columns("question", "확인할 내용", "answer", "답변");
        for (String q : Json.strings(s.intent, "questions")) {
            qs.row(q, review(s).path("answers").path(q).asText(""));
        }
        return d;
    }

    static String designId(int n) {
        return "D-" + String.format("%02d", n);
    }

    private static int countDesigned(JsonNode impacts, Map<String, JsonNode> notes) {
        int c = 0;
        for (JsonNode im : impacts) {
            c += notes.containsKey(im.path("target").asText()) ? 1 : 0;
        }
        return c;
    }

    // ---------------------------------------------------------------- 전환계획서

    private Doc cutover(Session s) {
        Doc d = cover(s, CUTOVER);
        boolean infra = isInfra(s);
        JsonNode sch = s.schedule == null ? Json.obj() : s.schedule;
        JsonNode ctx = s.context == null ? Json.obj() : s.context;

        Doc.Section sc = d.section("schedule", "1. 반영 일정");
        sc.text(join(" / ", sch.path("mode").asText(""), sch.path("note").asText("")));
        if (sch.path("freezeMoved").asBoolean(false)) {
            sc.text("변경 동결: " + sch.path("freezeNote").asText(""));
        }
        sc.table("summary", "").columns("item", "항목", "content", "내용")
                .row("운영 반영 예정일", range(sch.path("releaseMin").asText(""), sch.path("releaseMax").asText("")))
                .row("작업 시간대", sch.path("windowLabel").asText(""))
                .row("완료 예정일 (안정화 포함)", range(sch.path("completionMin").asText(""), sch.path("completionMax").asText("")))
                .row("긴급 변경 여부", sch.path("emergency").asBoolean(false) ? "긴급 변경" : "정기 변경");
        Doc.Table st = sc.table("steps", "단계별 일정").columns("step", "단계", "early", "빠르면", "late", "늦으면", "note", "산정 근거");
        for (JsonNode x : sch.path("steps")) {
            st.row(x.path("name").asText(), range(x.path("fromMin").asText(), x.path("toMin").asText()),
                    range(x.path("fromMax").asText(), x.path("toMax").asText()), x.path("note").asText());
        }
        st.empty("일정 계산 결과 없음");
        for (JsonNode b : sch.path("basis")) {
            sc.text("· " + b.asText());
        }

        Doc.Section tg = d.section("targets", "2. 반영 대상");
        Doc.Table it = tg.table("items", infra ? "구성 변경 항목" : "변경 항목").columns("seq", "번호", "kind", "구분", "target", "대상",
                "change", "변경 내용", "evidence", "근거", "isNew", "신규");
        int no = 1;
        boolean db = false;
        for (JsonNode im : s.trace.path("impacts")) {
            String kind = tx(im, "kind");
            db |= "TABLE".equals(kind) || "SQL".equals(kind);
            it.row(String.valueOf(no++), KIND.getOrDefault(kind, kind), tx(im, "target"), tx(im, "change"),
                    blankDash(tx(im, "evidence")), im.path("newItem").asBoolean(false) ? "신규" : "기존");
        }
        Doc.Table sv = tg.table("servers", "서버별 작업").columns("order", "순서", "server", "서버", "env", "환경", "role", "역할",
                "action", "작업", "method", "작업 방식", "downtime", "운영 서비스 중단(분)", "components", "대상 구성요소");
        int order = 1;
        int downtime = 0;
        List<String> downServers = new ArrayList<>();
        for (JsonNode x : s.infra == null ? Json.arr() : s.infra.path("servers")) {
            int min = x.path("downtimeMinutes").asInt();
            if (min > 0) {
                downtime += min;
                downServers.add(x.path("id").asText());
            }
            db |= x.path("role").asText("").startsWith("DB");
            sv.row(String.valueOf(order++), x.path("id").asText(), x.path("env").asText(), x.path("role").asText(),
                    x.path("actionLabel").asText(), x.path("method").asText(), String.valueOf(min),
                    String.join(", ", Json.strings(x, "changed")));
        }
        sv.empty("서버 작업 없음 (앱 배포만)");

        Doc.Section dt = d.section("downtime", "3. 서비스 중단");
        String downNote = s.infra == null ? "" : s.infra.path("downtime").path("note").asText("");
        // 분석이 적어 둔 설명이 있으면 그대로 쓰고, 없을 때만 표의 합계로 적는다
        dt.text(!downNote.isBlank() ? downNote
                : downtime > 0 ? "운영 서비스 중단 약 " + downtime + "분 (" + String.join(", ", downServers) + "). 정기 점검 시간에 작업하고 고객 사전 승인을 받습니다."
                : infra ? "운영 서비스 중단 없음 (분석 기준 — 이중화 서버를 한 대씩 작업)."
                        : "서버 작업이 없어 서비스 중단 시간을 계산하지 않았습니다. 배포 방식에 따른 중단 여부: " + Doc.TBD);

        Doc.Section pc = d.section("precheck", "4. 사전 확인");
        Doc.Table bt = pc.table("batches", "시간이 겹칠 수 있는 배치").columns("id", "배치 ID", "name", "배치명", "cycle", "주기 · 서버",
                "why", "관련 이유", "action", "조치 (중지·순연·재실행)");
        for (JsonNode b : ctx.path("batches")) {
            bt.row(b.path("id").asText(), b.path("name").asText(), b.path("cycle").asText(), b.path("why").asText(), Doc.TBD);
        }
        Doc.Table ift = pc.table("interfaces", "외부 연계").columns("id", "연계 ID", "name", "연계명", "partner", "상대 기관",
                "method", "방식", "notice", "사전 통보");
        for (JsonNode f : ctx.path("interfaces")) {
            ift.row(f.path("id").asText(), f.path("name").asText(), f.path("partner").asText(), f.path("method").asText(),
                    f.path("direct").asBoolean(false) ? "상대 기관 시험·통보 필요 — 일정 " + Doc.TBD : "직접 변경 없음 — 통보 여부 " + Doc.TBD);
        }
        Doc.Table inc = pc.table("incidents", "과거 장애에서 배운 점").columns("doc", "장애", "title", "제목", "lesson", "교훈",
                "evidence", "출처");
        for (JsonNode x : ctx.path("incidents")) {
            inc.row(x.path("docId").asText(), x.path("title").asText(), x.path("lesson").asText(), x.path("evidence").asText());
        }
        Doc.Table adv = pc.table("advisories", "취약점 공지 대조").columns("doc", "공지", "component", "구성요소", "installed", "운영 설치 버전",
                "fixedIn", "조치 버전", "verdict", "판정");
        for (JsonNode a : ctx.path("advisories")) {
            adv.row(join(" ", a.path("cve").asText(""), a.path("docId").asText("")), a.path("component").asText(), a.path("installed").asText(),
                    a.path("fixedIn").asText(), a.path("verdictLabel").asText());
        }
        Doc.Table prc = pc.table("procedures", "따를 절차서").columns("doc", "문서", "title", "제목", "use", "쓰임", "evidence", "출처");
        for (JsonNode p : ctx.path("procedures")) {
            prc.row(p.path("docId").asText(), p.path("title").asText(), p.path("use").asText(), p.path("evidence").asText());
        }

        Doc.Section pr = d.section("procedure", "5. 작업 순서");
        Doc.Table pt = pr.table("tasks", "").columns("seq", "순서", "task", "작업", "owner", "담당", "time", "예정 시각", "check", "확인 방법");
        int n = 1;
        pt.row(String.valueOf(n++), "작업 전 백업" + (db ? " (DB 포함 — 테이블·SQL 또는 DB 서버 변경이 있습니다)" : ""), Doc.TBD, Doc.TBD, Doc.TBD);
        boolean anyProd = false;
        for (JsonNode x : s.infra == null ? Json.arr() : s.infra.path("servers")) {
            if ("PRD".equals(x.path("env").asText())) {
                anyProd = true;
                pt.row(String.valueOf(n++), x.path("id").asText() + " " + x.path("actionLabel").asText() + " — " + x.path("method").asText(),
                        Doc.TBD, Doc.TBD, Doc.TBD);
            }
        }
        if (!anyProd) {
            pt.row(String.valueOf(n++), "운영 배포 — 변경 항목 " + s.trace.path("impacts").size() + "건 반영", Doc.TBD, Doc.TBD, Doc.TBD);
        }
        pt.row(String.valueOf(n++), "반영 후 확인 — 6장의 확인 항목 수행", Doc.TBD, Doc.TBD, "6장 결과 기재");
        pt.row(String.valueOf(n), "작업 완료 보고", Doc.TBD, Doc.TBD, Doc.TBD);
        pr.text("운영 서버 작업 순서는 분석 결과의 서버 순서를 그대로 옮겼습니다. 담당·시각·확인 방법은 작업자가 정합니다.");

        Doc.Section rb = d.section("rollback", "6. 되돌리기 계획과 반영 후 확인");
        rb.table("rollback", "되돌리기 계획").columns("item", "항목", "content", "내용")
                .row("되돌리기 판단 기준", Doc.TBD)
                .row("되돌리기 방법", Doc.TBD)
                .row("되돌리기 예상 시간", Doc.TBD)
                .row("데이터 되돌리기", db ? "DB 변경이 포함됩니다 — 데이터 되돌리기 절차 " + Doc.TBD : "분석 기준 DB 변경 없음");
        Doc.Table rg = rb.table("postcheck", "반영 후 확인 항목 (회귀 시험)").columns("id", "TC ID", "name", "TC 명", "result", "결과");
        for (String id : Json.strings(s.artifacts, "regressionTcs")) {
            ArtifactIndex.TestCase c = index.testCases.get(id);
            rg.row(id, c == null ? "" : c.name(), Doc.AFTER);
        }
        rg.empty("회귀 시험 대상 없음");
        JsonNode steps = sch.path("steps");
        if (steps.size() > 0) {
            JsonNode last = steps.get(steps.size() - 1);
            rb.text(last.path("name").asText() + ": " + range(last.path("fromMin").asText(), last.path("toMax").asText()) + " (" + last.path("note").asText() + ")");
        }

        Doc.Section ct = d.section("contacts", "7. 비상 연락");
        ct.table("contacts", "").columns("role", "역할", "name", "이름", "phone", "연락처")
                .row("작업 책임자", Doc.TBD, Doc.TBD)
                .row("고객 담당자", Doc.TBD, Doc.TBD);
        return d;
    }

    static String range(String a, String b) {
        if (a.isBlank() && b.isBlank()) {
            return "";
        }
        return a.equals(b) || b.isBlank() ? a : a + " ~ " + b;
    }

    private static String blankDash(String s) {
        return s == null || s.isBlank() ? "—" : s;
    }

    // ---------------------------------------------------------------- 테스트 결과서

    /** 결과·수행일을 채울 표 → 그 표에서 시험 번호가 든 열 */
    private static final Map<String, String> RESULT_TABLES = Map.of("unit", "seq", "modify", "id", "regression", "id", "interfaces", "id",
            "batches", "id", "incidents", "doc");

    /**
     * 테스트 시나리오에 올린 결과를 채운 문서. 결과를 올리지 않은 항목은 [수행 후 기재] 로 남는다.
     * 결과 값은 올릴 때 검사를 통과한 것만 들어 있다 (EvidenceStore).
     */
    private Doc testResult(Session s) {
        List<JsonNode> results = evidence == null ? List.of() : evidence.load(s.id);
        if (results.isEmpty() && !s.id.isBlank()) {
            throw new IllegalStateException("시험 결과를 먼저 올리세요 — ripple evidence " + s.id + " <결과 폴더>");
        }
        Map<String, JsonNode> byId = new LinkedHashMap<>();
        results.forEach(r -> byId.put(r.path("id").asText(), r));
        Doc d = test(s);
        Doc out = cover(s, TEST_RESULT);
        out.sections.addAll(d.sections);
        for (Doc.Section sec : out.sections) {
            for (Doc.Table t : sec.tables) {
                String idCol = RESULT_TABLES.get(t.key);
                int ic = idCol == null ? -1 : t.columnKeys.indexOf(idCol);
                int rc = t.columnKeys.indexOf("result");
                int dc = t.columnKeys.indexOf("date");
                if (ic < 0 || rc < 0) {
                    continue;
                }
                for (List<String> row : t.rows) {
                    JsonNode r = byId.get(row.get(ic));
                    if (r == null) {
                        continue;
                    }
                    row.set(rc, EvidenceStore.STATUS.getOrDefault(r.path("status").asText(), r.path("status").asText()));
                    if (dc >= 0) {
                        row.set(dc, blankDash(r.path("date").asText("")));
                    }
                }
            }
        }
        Doc.Section ev = out.section("evidence", "6. 증적");
        // 캡처는 양식이 요구할 때만 문서에 넣는다 (deliverables.yaml 의 testResult.capture: required)
        boolean capture = !s.id.isBlank() && layout().captureRequired();
        ev.text("올린 결과 " + results.size() + "건." + (capture
                ? " 양식이 화면 캡처를 요구합니다 — 캡처는 올릴 때 그림 파일인지 확인했고 지문(sha256)을 남겼습니다. 캡처 속 내용이 맞는지는 사람이 봅니다."
                : " 이 양식은 화면 캡처를 요구하지 않아 결과만 적습니다. 올린 캡처가 있으면 파일 이름과 지문만 남깁니다."));
        Doc.Table et = ev.table("evidence", "").columns("id", "시험 번호", "result", "결과", "date", "수행일", "by", "수행자", "file", "캡처 파일",
                "hash", "지문 (앞 12자)", "note", "비고");
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (JsonNode r : results) {
            String status = r.path("status").asText();
            counts.merge(EvidenceStore.STATUS.getOrDefault(status, status), 1, Integer::sum);
            String file = r.path("file").asText("");
            String hash = r.path("sha256").asText("");
            et.row(r.path("id").asText(), EvidenceStore.STATUS.getOrDefault(status, status), blankDash(r.path("date").asText("")),
                    blankDash(r.path("by").asText("")), blankDash(file), hash.isBlank() ? "—" : hash.substring(0, Math.min(12, hash.length())),
                    blankDash(r.path("note").asText("")));
            if (capture && !file.isBlank()) {
                ev.images.add(new Doc.Image(r.path("id").asText() + " — " + EvidenceStore.STATUS.getOrDefault(status, status), file,
                        evidence.image(s.id, file), r.path("width").asInt(), r.path("height").asInt()));
            }
        }
        List<String> parts = new ArrayList<>();
        counts.forEach((k, v) -> parts.add(k + " " + v));
        int total = TestScript.ids(s).size();
        out.meta("시험 결과", parts.isEmpty() ? "" : String.join(" · ", parts) + " / 전체 " + total + "건 중 " + results.size() + "건 수행");
        return out;
    }

    /** 단위 테스트의 기대 결과 — 변경 내용이 그대로 반영되는 것. 변경 내용이 비어 있으면 사람이 적는다. */
    private static String expected(String change, boolean isNew) {
        if (change.isBlank()) {
            return Doc.TBD;
        }
        return "다음이 반영되어 원하는 값·화면이 나온다: " + change + (isNew ? " (새로 만든 것이 동작한다)" : "");
    }

    // ---------------------------------------------------------------- 테스트 시나리오

    private Doc test(Session s) {
        Doc d = cover(s, TEST);
        JsonNode ctx = s.context == null ? Json.obj() : s.context;
        List<String> tcs = Json.strings(s.artifacts, "tcs");
        List<String> reg = Json.strings(s.artifacts, "regressionTcs");

        Doc.Section un = d.section("unit", "1. 단위 테스트");
        un.text("고칠 곳마다 한 줄입니다. 대상과 변경 내용은 영향 추적 결과를 그대로 옮겼습니다. 기대 결과는 그 변경이 반영되어 원하는 값·화면이 나오는 것이고, 결과는 성공·실패로 적습니다.");
        Doc.Table ut = un.table("unit", "").columns("seq", "번호", "kind", "구분", "target", "대상", "change", "변경 내용",
                "expected", "기대 결과", "date", "수행일", "result", "결과");
        int no = 1;
        for (JsonNode im : s.trace.path("impacts")) {
            String kind = tx(im, "kind");
            ut.row(TestScript.unitId(no++), KIND.getOrDefault(kind, kind), tx(im, "target"), tx(im, "change"),
                    expected(tx(im, "change"), im.path("newItem").asBoolean(false)), Doc.AFTER, Doc.AFTER);
        }
        ut.empty("고칠 곳 없음");

        Doc.Section mo = d.section("modify", "2. 고쳐 쓸 테스트케이스");
        mo.text("이번 변경으로 내용이 달라지는 기존 테스트케이스입니다. 고친 뒤 통합 테스트에 넣습니다.");
        Doc.Table mt = mo.table("modify", "").columns("id", "TC ID", "name", "TC 명", "reqId", "요구사항 ID", "screen", "화면",
                "edit", "고칠 내용", "result", "결과");
        for (String id : tcs) {
            ArtifactIndex.TestCase c = index.testCases.get(id);
            mt.row(id, c == null ? "" : c.name(), c == null ? "" : c.requirementId(), c == null ? "—" : blankDash(join(" ", c.screenId(), screenName(c.screenId()))),
                    Doc.TBD, Doc.AFTER);
        }
        mt.empty("고쳐 쓸 테스트케이스 없음");

        Doc.Section in = d.section("integration", "3. 통합 테스트 (회귀)");
        Doc.Table rt = in.table("regression", "회귀 테스트케이스").columns("id", "TC ID", "name", "TC 명", "reqId", "요구사항 ID",
                "screen", "화면", "date", "수행일", "result", "결과");
        for (String id : reg) {
            ArtifactIndex.TestCase c = index.testCases.get(id);
            rt.row(id, c == null ? "" : c.name(), c == null ? "" : c.requirementId(), c == null ? "—" : blankDash(join(" ", c.screenId(), screenName(c.screenId()))),
                    Doc.AFTER, Doc.AFTER);
        }
        rt.empty("회귀 대상 없음");
        Doc.Table it = in.table("interfaces", "외부 연계 시험").columns("id", "연계 ID", "name", "연계명", "partner", "상대 기관",
                "method", "방식", "how", "시험 방법", "result", "결과");
        for (JsonNode f : ctx.path("interfaces")) {
            it.row(f.path("id").asText(), f.path("name").asText(), f.path("partner").asText(), f.path("method").asText(),
                    f.path("direct").asBoolean(false) ? "상대 기관과 연계 시험" : "송수신 결과 확인 (" + f.path("why").asText() + ")", Doc.AFTER);
        }
        Doc.Table bt = in.table("batches", "배치 회귀 실행").columns("id", "배치 ID", "name", "배치명", "cycle", "주기 · 서버",
                "why", "관련 이유", "result", "결과");
        for (JsonNode b : ctx.path("batches")) {
            bt.row(b.path("id").asText(), b.path("name").asText(), b.path("cycle").asText(), b.path("why").asText(), Doc.AFTER);
        }

        Doc.Section pv = d.section("prevention", "4. 재발 방지 확인");
        pv.text("같은 곳에서 났던 과거 장애입니다. 교훈이 이번 변경에서도 지켜지는지 확인합니다.");
        Doc.Table pt = pv.table("incidents", "").columns("doc", "장애", "title", "제목", "overlap", "겹치는 곳", "lesson", "교훈",
                "evidence", "출처", "result", "확인 결과");
        for (JsonNode x : ctx.path("incidents")) {
            pt.row(x.path("docId").asText(), x.path("title").asText(), String.join(", ", Json.strings(x, "overlap")), x.path("lesson").asText(),
                    x.path("evidence").asText(), Doc.AFTER);
        }
        pt.empty("관련 장애 이력 없음");

        Doc.Section sm = d.section("summary", "5. 시험 범위 요약");
        sm.table("summary", "").columns("item", "항목", "count", "건수")
                .row("단위 테스트", String.valueOf(s.trace.path("impacts").size()))
                .row("고쳐 쓸 테스트케이스", String.valueOf(tcs.size()))
                .row("회귀 테스트케이스", String.valueOf(reg.size()))
                .row("외부 연계 시험", String.valueOf(ctx.path("interfaces").size()))
                .row("배치 회귀 실행", String.valueOf(ctx.path("batches").size()))
                .row("재발 방지 확인", String.valueOf(ctx.path("incidents").size()));
        return d;
    }
}
