package com.ripple.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.graph.CodeGraph;
import com.ripple.graph.GraphBuilder;
import com.ripple.graph.GraphQueries;
import com.ripple.harness.ArtifactMapper;
import com.ripple.harness.CoherenceChecker;
import com.ripple.harness.EffortCalculator;
import com.ripple.harness.Evaluator;
import com.ripple.harness.ReportWriter;
import com.ripple.harness.RiskCalculator;
import com.ripple.index.ArtifactIndex;
import com.ripple.log.DecisionLog;
import com.ripple.log.Journal;
import com.ripple.log.Metrics;
import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 단일 엔진 — 채팅(MCP)·API·CLI 가 모두 이 상태머신을 쓴다.
 * 순서 위반·하네스 단계 제출은 거부하고, 게이트 거부 사유를 그대로 돌려준다.
 */
public final class RippleEngine {
    private static final DateTimeFormatter ID_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public final Spec spec;
    public final Path workDir;
    private final Clock clock;
    private final com.ripple.log.UsageLog usage;
    private ArtifactIndex index;
    private CodeGraph graph;
    private GraphQueries queries;
    private com.ripple.knowledge.KnowledgeIndex knowledge;
    private com.ripple.infra.InfraIndex infra;
    private Gates gates;
    private final CrValidator crValidator;
    private final DecisionLog decisions;
    private final Journal journal;
    private final Metrics metrics;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    /** 세션 파일을 마지막으로 읽거나 쓴 시각 — 다른 프로세스(채팅 MCP)가 고친 파일을 대시보드가 다시 읽게 한다 */
    private final Map<String, Long> sessionStamp = new ConcurrentHashMap<>();
    private final Object fileLock = new Object();

    public RippleEngine(Spec spec, Path workDir, Clock clock) {
        this.spec = spec;
        this.workDir = workDir;
        this.clock = clock;
        this.crValidator = new CrValidator(spec);
        this.decisions = new DecisionLog(workDir);
        this.journal = new Journal(workDir);
        this.metrics = new Metrics(workDir);
        this.usage = new com.ripple.log.UsageLog(workDir);
    }

    /** 같은 프로젝트·같은 작업 폴더로 설정을 다시 읽은 엔진 (다른 프로세스가 단가·기준 산출물을 바꿨을 때). */
    public RippleEngine reopened() {
        return new RippleEngine(new Spec(spec.root), workDir, clock);
    }

    public RippleEngine(Spec spec) {
        this(spec, spec.root.resolve(com.ripple.util.Yaml.str(spec.project, "work")), Clock.system(ZoneId.of("Asia/Seoul")));
    }

    // ------------------------------------------------------------------ 지연 초기화

    public synchronized ArtifactIndex index() {
        if (index == null) {
            index = new ArtifactIndex(spec);
        }
        return index;
    }

    public synchronized CodeGraph graph() {
        if (graph == null) {
            graph = new GraphBuilder(spec, index()).build();
        }
        return graph;
    }

    public synchronized GraphQueries queries() {
        if (queries == null) {
            queries = new GraphQueries(graph(), index(), spec.terms());
        }
        return queries;
    }

    /** 지식 문서 검색 색인 (RAG) — approved 문서만. */
    public synchronized com.ripple.knowledge.KnowledgeIndex knowledge() {
        if (knowledge == null) {
            knowledge = new com.ripple.knowledge.KnowledgeIndex(spec);
        }
        return knowledge;
    }

    /** 지식 문서를 새로 올리거나 승인했을 때 — 다음 조회에서 색인을 다시 만든다. */
    public synchronized void reloadKnowledge() {
        knowledge = null;
    }

    /** 파일 → 지식 문서 수집기. */
    public com.ripple.ingest.Ingestor ingestor() {
        return new com.ripple.ingest.Ingestor(spec, workDir);
    }

    /** 운영 환경 구성 목록 (sample-infra) — 인프라·보안 CR 의 서버·구성요소·방화벽·점검 시간. */
    public synchronized com.ripple.infra.InfraIndex infra() {
        if (infra == null) {
            infra = new com.ripple.infra.InfraIndex(spec);
        }
        return infra;
    }

    public com.ripple.infra.InfraQueries infraQueries() {
        return new com.ripple.infra.InfraQueries(infra());
    }

    public synchronized Gates gates() {
        if (gates == null) {
            gates = new Gates(spec, index(), graph(), this::knowledge, infra());
        }
        return gates;
    }

    public CrValidator crValidator() {
        return crValidator;
    }

    private String now() {
        return ZonedDateTime.now(clock).format(TS_FMT);
    }

    // ------------------------------------------------------------------ 세션

    public Session start(String crRef, String mode) {
        // 자유 문장으로 만든 초안(CR-901~)은 요청서 폴더가 아니라 work/drafts 에 있다 — 번호만으로 다시 분석할 수 있게 거기서도 찾는다
        if (crRef != null && crRef.matches("CR-\\d{3}")
                && !Files.exists(spec.crPath("cases").resolve(crRef + ".json")) && !Files.exists(spec.crPath("cases").resolve(crRef + ".xlsx"))) {
            Path draft = workDir.resolve("drafts").resolve(crRef + ".json");
            if (Files.exists(draft)) {
                crRef = draft.toAbsolutePath().toString();
            }
        }
        JsonNode cr = crValidator.load(crRef);
        List<String> errors = crValidator.validate(cr);
        String crId = Json.text(cr, "crId");
        if (!errors.isEmpty()) {
            decisions.record(now(), "-", "INTAKE", "REJECT", String.join(" / ", errors), crRef, "양식 오류 " + errors.size() + "건");
            throw new IllegalArgumentException("CR 양식 오류 " + errors.size() + "건: " + String.join("; ", errors));
        }
        Session s = new Session();
        String base = crId + "-" + ZonedDateTime.now(clock).format(ID_FMT);
        String id = base;
        int n = 2;
        while (sessions.containsKey(id) || Files.exists(sessionFile(id))) {
            id = base + "-" + n++;
        }
        s.id = id;
        s.crId = crId;
        s.mode = mode;
        s.specHash = spec.specHash;
        s.createdAt = now();
        s.startedMillis = clock.millis();
        s.cr = cr;
        s.completedPhases.add("INTAKE");
        s.phase = nextAfter("INTAKE");
        sessions.put(s.id, s);
        decisions.record(now(), s.id, "INTAKE", "ACCEPT", s.cr.path("draft").asBoolean(false)
                ? "자유 문장 → 요청서 초안 (빈칸 " + s.cr.path("missingFields").size() + ")" : "CR 양식 검증 통과", crRef, "다음 " + s.phase);
        instruction(s);
        persist(s);
        return s;
    }

    /**
     * 자유 문장으로 시작 — 하네스가 요청서 초안(CR-901~)을 만들어 work/drafts 에 저장하고 같은 INTAKE 를 거친다.
     * hints: 아는 칸(title·department·requester·desiredDate·urgency·reason)
     */
    public Session startFromText(String text, Map<String, String> hints, String mode) {
        java.util.Set<String> used = new java.util.HashSet<>();
        Path drafts = workDir.resolve("drafts");
        for (Path dir : List.of(spec.crPath("cases"), drafts)) {
            if (Files.isDirectory(dir)) {
                try (var st = Files.list(dir)) {
                    st.forEach(p -> used.add(p.getFileName().toString().replaceAll("\\.(json|xlsx)$", "")));
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
        }
        ObjectNode cr = CrDrafter.draft(text, hints, ZonedDateTime.now(clock).toLocalDate(), used);
        Path file = drafts.resolve(Json.text(cr, "crId") + ".json");
        Json.write(file, cr);
        return start(file.toString(), mode);
    }

    /**
     * 담당자 검토·승인 — 분석이 끝난 세션에만. AI·하네스 판정을 바꾸면 사유 필수, 승인은 검토자 이름 필수.
     * 모든 변경은 결정 기록(REVIEW)에 남고, 세션 review.history 에 이력이 쌓인다.
     */
    public Session review(String sessionId, JsonNode in) {
        Session s = get(sessionId);
        synchronized (s) {
            if (!s.isComplete()) {
                throw new IllegalStateException("분석이 끝난 세션만 검토할 수 있습니다 (현재 " + s.phase + ")");
            }
            List<String> errors = new ArrayList<>();
            String status = Json.text(in, "status") == null ? "DRAFT" : Json.text(in, "status");
            if (!List.of("DRAFT", "APPROVED", "REJECTED").contains(status)) {
                errors.add("status 는 DRAFT·APPROVED·REJECTED 중 하나입니다");
            }
            String reviewer = Json.text(in, "reviewer");
            if (!"DRAFT".equals(status) && (reviewer == null || reviewer.isBlank())) {
                errors.add("승인·반려는 검토자 이름이 필요합니다");
            }
            String scope = Json.text(in, "scopeDecision");
            if (scope != null && !scope.equals(Json.text(s.scope, "decision"))) {
                if (!spec.scopeDecisions().contains(scope)) {
                    errors.add("범위 판정 값이 아닙니다: " + scope);
                }
                if (Json.text(in, "scopeReason") == null || Json.text(in, "scopeReason").strip().length() < 2) {
                    errors.add("범위 판정을 바꾸려면 사유가 필요합니다");
                }
            }
            String risk = Json.text(in, "riskLevel");
            if (risk != null && !risk.equals(Json.text(s.risk, "level"))) {
                if (!List.of("HIGH", "MEDIUM", "LOW").contains(risk)) {
                    errors.add("위험도 값이 아닙니다: " + risk);
                }
                if (Json.text(in, "riskReason") == null || Json.text(in, "riskReason").strip().length() < 2) {
                    errors.add("위험도를 바꾸려면 사유가 필요합니다");
                }
            }
            if (in.has("finalMd") && !in.get("finalMd").isNull() && (!in.get("finalMd").isNumber() || in.get("finalMd").asDouble() <= 0)) {
                errors.add("확정 공수(finalMd)는 0보다 큰 숫자여야 합니다");
            }
            in.path("unitPrices").fields().forEachRemaining(e -> {
                if (!e.getValue().isNull() && (!e.getValue().isNumber() || e.getValue().asDouble() < 0)) {
                    errors.add("단가는 0 이상 숫자여야 합니다: " + e.getKey());
                }
            });
            if (!errors.isEmpty()) {
                throw new IllegalArgumentException(String.join(" / ", errors));
            }
            ObjectNode r = Json.obj();
            r.put("status", status);
            r.put("reviewer", reviewer == null ? "" : reviewer.strip());
            r.put("at", now());
            for (String k : List.of("scopeDecision", "scopeReason", "riskLevel", "riskReason", "note", "customer")) {
                if (Json.text(in, k) != null && !Json.text(in, k).isBlank()) {
                    r.put(k, Json.text(in, k).strip());
                }
            }
            if (in.has("finalMd") && in.get("finalMd").isNumber()) {
                r.put("finalMd", in.get("finalMd").asDouble());
            }
            r.set("unitPrices", in.has("unitPrices") ? in.get("unitPrices").deepCopy() : Json.obj());
            r.set("answers", in.has("answers") ? in.get("answers").deepCopy() : Json.obj());
            ArrayNode history = s.review != null && s.review.has("history") ? (ArrayNode) s.review.get("history").deepCopy() : Json.arr();
            ObjectNode h = history.addObject();
            h.put("at", r.path("at").asText());
            h.put("status", status);
            h.put("reviewer", r.path("reviewer").asText());
            List<String> changes = new ArrayList<>();
            if (r.has("scopeDecision") && !r.path("scopeDecision").asText().equals(Json.text(s.scope, "decision"))) {
                changes.add("범위 " + Json.text(s.scope, "decision") + "→" + r.path("scopeDecision").asText());
            }
            if (r.has("riskLevel") && !r.path("riskLevel").asText().equals(Json.text(s.risk, "level"))) {
                changes.add("위험도 " + Json.text(s.risk, "level") + "→" + r.path("riskLevel").asText());
            }
            if (r.has("finalMd")) {
                changes.add("확정 공수 " + r.path("finalMd").asDouble() + " MD");
            }
            h.put("changes", String.join(", ", changes));
            r.set("history", history);
            s.review = r;
            decisions.record(now(), s.id, "REVIEW", status, changes.isEmpty() ? "판정 유지" : String.join(", ", changes),
                    r.path("reviewer").asText(), "검토 " + history.size() + "회째");
            persist(s);
            return s;
        }
    }

    /** 현재 단계 지시문 — 고정 지시문 + 이번 CR 맥락 (조립해 세션에 남긴다). */
    public String instruction(Session s) {
        if (s.isComplete()) {
            return "분석 완료 — ripple_get_report 로 분석서를 확인하세요";
        }
        if (!spec.isAgentPhase(s.phase)) {
            return spec.promptFor(s.phase);
        }
        String text = new PromptComposer(this).compose(s.phase, s);
        s.prompts.put(s.phase, text);
        return text;
    }

    /** 분석 파일이 있는데 읽지 못함 (비어 있거나 중간에 잘림) — 없는 분석과 구별한다. 파일은 지우지 않는다. */
    public static final class BrokenSession extends IllegalStateException {
        public final Path file;

        BrokenSession(Path file, Throwable cause) {
            super("분석 파일이 깨져 읽지 못했습니다: " + file + " — 파일은 그대로 두었습니다. 백업이 있으면 그것으로 바꾸고, 없으면 이 파일을 다른 곳으로 옮긴 뒤 다시 분석하세요", cause);
            this.file = file;
        }
    }

    /** 분석 번호로 쓸 수 있는 글자 — 폴더를 벗어나는 표기(../, 드라이브, 구분자)는 받지 않는다. */
    private static final java.util.regex.Pattern SESSION_ID = java.util.regex.Pattern.compile("[A-Za-z0-9가-힣_.()\\[\\] -]{1,160}");

    public Session get(String id) {
        if (id == null || id.contains("..") || !SESSION_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("없는 세션: " + id);
        }
        Session s;
        // 쓰기(persist)와 같은 잠금 — 이 프로세스가 쓰는 도중의 파일을 '다른 프로세스가 고친 것'으로 잘못 읽어 들이지 않게
        synchronized (fileLock) {
            s = sessions.get(id);
            Path f = sessionFile(id);
            long stamp = stamp(f);
            // 처음 보거나, 다른 프로세스가 파일을 더 새로 고쳤으면(채팅으로 진행 중인 분석) 다시 읽는다
            if (stamp > 0 && (s == null || stamp > sessionStamp.getOrDefault(id, 0L))) {
                Session read;
                try {
                    read = Json.MAPPER.convertValue(Json.read(f), Session.class);
                } catch (RuntimeException e) {
                    throw new BrokenSession(f, e);
                }
                if (read == null || read.id == null) {
                    throw new BrokenSession(f, null);
                }
                s = read;
                sessions.put(id, s);
                sessionStamp.put(id, stamp);
            }
        }
        if (s == null) {
            throw new IllegalArgumentException("없는 세션: " + id);
        }
        return s;
    }

    public SubmitResult submit(String sessionId, String phase, JsonNode payload) {
        Session s = get(sessionId);
        synchronized (s) {
            s.submissions++;
            if (s.isComplete()) {
                return rejectAndLog(s, phase, List.of("[ORDER] 이미 완료된 세션입니다"));
            }
            if (!spec.phaseIds().contains(phase)) {
                return rejectAndLog(s, phase, List.of("[ORDER] 알 수 없는 단계: " + phase + " — 단계: " + spec.phaseIds()));
            }
            if (!spec.isAgentPhase(phase)) {
                return rejectAndLog(s, phase, List.of("[ORDER] " + phase + " 는 하네스 단계입니다 — 에이전트가 제출할 수 없습니다 (지금은 "
                        + s.phase + " 단계)"));
            }
            if (!phase.equals(s.phase)) {
                return rejectAndLog(s, phase, List.of("[ORDER] 지금은 " + s.phase + " 단계입니다 (" + phase + " 제출 불가)"));
            }
            List<String> errors = gates().check(phase, payload, s);
            if (!errors.isEmpty()) {
                return rejectAndLog(s, phase, errors);
            }
            switch (phase) {
                case "INTENT" -> {
                    s.intent = payload;
                    s.candidates = candidatesJson(payload);
                }
                case "TRACE" -> {
                    s.trace = normalizeTrace(payload);
                    s.evidenceLevels = evidenceLevels(s);
                }
                case "SCOPE" -> s.scope = payload;
                case "IMPROVE" -> s.improve = payload;
                default -> {
                }
            }
            s.completedPhases.add(phase);
            decisions.record(now(), s.id, phase, "ACCEPT", "게이트 통과 " + spec.gates(phase), summary(phase, payload),
                    "제출 " + s.submissions + "회째");
            s.phase = nextAfter(phase);
            List<String> warnings = runHarness(s);
            persist(s);
            SubmitResult r = new SubmitResult();
            r.sessionId = s.id;
            r.accepted = true;
            r.phase = phase;
            r.nextPhase = s.phase;
            r.completed = s.isComplete();
            r.instruction = instruction(s);
            persist(s);
            r.reportPath = s.reportPath;
            r.warnings.addAll(warnings);
            return r;
        }
    }

    private SubmitResult rejectAndLog(Session s, String phase, List<String> errors) {
        s.rejections.merge(phase == null ? "?" : phase, 1, Integer::sum);
        for (String e : errors) {
            if (s.rejectionLog.size() < 50) {
                s.rejectionLog.add(phase + ": " + e);
            }
        }
        decisions.record(now(), s.id, phase, "REJECT", errors.get(0) + (errors.size() > 1 ? " 외 " + (errors.size() - 1) + "건" : ""),
                "", "거부 " + s.totalRejections() + "회째");
        SubmitResult r = SubmitResult.reject(s, errors);
        if (phase != null && phase.equals(s.phase) && spec.isAgentPhase(phase)) {
            r.instruction = instruction(s);   // 거부 사유가 들어간 지시문으로 다시 조립
        }
        persist(s);
        return r;
    }

    private String nextAfter(String phase) {
        List<String> ids = spec.phaseIds();
        int i = ids.indexOf(phase);
        return i + 1 < ids.size() ? ids.get(i + 1) : "DONE";
    }

    /** 다음 에이전트 단계가 나올 때까지 하네스 단계를 자동 실행. */
    private List<String> runHarness(Session s) {
        List<String> warnings = new ArrayList<>();
        while (!s.isComplete() && !spec.isAgentPhase(s.phase)) {
            String p = s.phase;
            switch (p) {
                case "ARTIFACT_MAP" -> {
                    s.infra = new com.ripple.infra.InfraAnalyzer(infra(), spec.effortReference).analyze(s.cr, s.intent, s.trace);
                    ObjectNode a = new ArtifactMapper(index()).map(s.trace, s.scope);
                    com.ripple.infra.InfraAnalyzer.enrichArtifacts(a, s.infra, index());
                    s.context = new com.ripple.harness.ContextLinker(index(), knowledge(), infra()).link(s.cr, s.intent, s.trace, s.infra);
                    a.set("interfaces", s.context.path("interfaces").deepCopy());
                    a.set("batchJobs", s.context.path("batches").deepCopy());
                    s.artifacts = a;
                }
                case "RISK" -> s.risk = new RiskCalculator(spec.riskRules).calculate(s.intent, s.trace, s.candidates, s.artifacts, s.infra);
                case "EFFORT_BASIS" -> {
                    ObjectNode e = new EffortCalculator(spec.effortReference, spec.rateCard).calculate(s.intent, s.trace, s.artifacts, s.infra);
                    ObjectNode prec = new com.ripple.harness.PrecedentFinder(knowledge(), spec.knowledgeSchema).find(s.cr, s.intent, e);
                    e.set("precedents", prec);
                    ((ArrayNode) e.get("basis")).add("유사 과거 CR(PRECEDENT): " + prec.path("note").asText());
                    List<String> precIds = new ArrayList<>();
                    prec.path("items").forEach(x -> precIds.add(x.path("docId").asText()));
                    ObjectNode split = new com.ripple.harness.ContextLinker(index(), knowledge(), infra()).roleSplit(precIds);
                    if (split != null) {
                        prec.set("roleSplit", split);
                        List<String> parts = new ArrayList<>();
                        split.path("shares").fields().forEachRemaining(f -> parts.add(f.getKey() + " " + Math.round(f.getValue().asDouble() * 100) + "%"));
                        ((ArrayNode) e.get("basis")).add("유사 과거 CR 실제 투입 비율(타임시트 " + split.path("totalMd").asDouble() + " MD): "
                                + String.join(" · ", parts));
                    }
                    Map<String, Object> contract = com.ripple.util.Yaml.map(spec.project, "contract");
                    // 시연용: -Dripple.contract=FIXED 또는 환경변수 RIPPLE_CONTRACT=FIXED 로 설정 파일을 고치지 않고 바꿔 볼 수 있다 (규칙 지문 그대로)
                    String ctype = System.getProperty("ripple.contract", System.getenv().getOrDefault("RIPPLE_CONTRACT", com.ripple.util.Yaml.str(contract, "type")));
                    boolean fixed = "FIXED".equalsIgnoreCase(ctype);
                    List<String> touchedReq = new ArrayList<>();
                    s.artifacts.path("requirements").forEach(x -> touchedReq.add(x.asText()));
                    s.artifacts.path("screens").forEach(x -> {   // 고칠 화면의 요구사항도 같은 업무 영역
                        com.ripple.index.ArtifactIndex.Screen sc = index().screens.get(x.asText());
                        if (sc != null && !sc.requirementId().isBlank() && !touchedReq.contains(sc.requirementId())) {
                            touchedReq.add(sc.requirementId());
                        }
                    });
                    e.set("tradeoff", new com.ripple.harness.TradeoffPlanner(index())
                            .plan(Json.text(s.scope, "decision"), touchedReq, e, fixed, com.ripple.util.Yaml.str(contract, "fixedDoc"),
                                    s.infra != null && s.infra.path("isInfra").asBoolean(false)));
                    s.effort = e;
                    s.schedule =new com.ripple.harness.SchedulePlanner(spec.scheduleRules, infra().maintenance)
                            .plan(s.cr, s.intent, s.risk, s.effort, s.infra);
                }
                case "COHERENCE" -> {
                    s.coherence = new CoherenceChecker().check(s);
                    s.coherence.path("warnings").forEach(w -> warnings.add(w.path("message").asText()));
                }
                case "REPORT" -> finish(s);
                default -> throw new IllegalStateException("구현되지 않은 하네스 단계: " + p);
            }
            s.completedPhases.add(p);
            decisions.record(now(), s.id, p, "HARNESS", "규칙 실행", "", harnessSummary(s, p));
            s.phase = nextAfter(p);
        }
        return warnings;
    }

    private void finish(Session s) {
        s.durationMillis = clock.millis() - s.startedMillis;
        Path gold = spec.crPath("gold").resolve(s.crId + ".json");
        if (Files.exists(gold)) {
            s.accuracy = new Evaluator().evaluate(s, Json.read(gold));
        }
        String ts = now();
        s.journalPath = relToRoot(journal.write(s, ts));
        String md = new ReportWriter(index()).render(s, ts);
        Path report = workDir.resolve("reports").resolve(s.id + ".md");
        Files2.write(report, md);
        s.reportPath = relToRoot(report);
        s.completedAt = ts;
        metrics.record(s, ts);
    }

    /** 저장소 루트 기준 상대 경로 (다른 드라이브 등 상대화가 안 되면 절대 경로). */
    private String relToRoot(Path p) {
        try {
            return Files2.slash(spec.root.relativize(p.toAbsolutePath().normalize()));
        } catch (IllegalArgumentException e) {
            return Files2.slash(p.toAbsolutePath().normalize());
        }
    }

    private String harnessSummary(Session s, String p) {
        return switch (p) {
            case "ARTIFACT_MAP" -> "요구사항 " + s.artifacts.path("requirements").size() + ", 화면 " + s.artifacts.path("screens").size()
                    + ", TC " + s.artifacts.path("tcs").size() + ", 회귀 " + s.artifacts.path("regressionTcs").size()
                    + (s.infra != null && s.infra.path("isInfra").asBoolean(false) ? " · " + s.infra.path("categoryLabel").asText() + " 서버 "
                    + s.infra.path("servers").size() + "대(운영 " + s.infra.path("prodServers").asInt() + ") " + s.infra.path("downtime").path("note").asText() : "")
                    + (s.context == null ? "" : " · 연계 " + s.context.path("interfaces").size() + " 배치 " + s.context.path("batches").size()
                    + " 과거 장애 " + s.context.path("incidents").size() + " 취약점 공지 " + s.context.path("advisories").size());
            case "RISK" -> s.risk.path("level").asText() + " (" + s.risk.path("score").asInt() + "점)";
            case "EFFORT_BASIS" -> s.effort.path("min").asDouble() + "~" + s.effort.path("max").asDouble() + " MD, 유사 실적 "
                    + s.effort.path("precedents").path("n").asInt() + "건 " + s.effort.path("precedents").path("gap").asText()
                    + (s.schedule == null ? "" : ", 완료 예정 " + s.schedule.path("completionMin").asText() + "~" + s.schedule.path("completionMax").asText()
                    + " " + s.schedule.path("status").asText());
            case "COHERENCE" -> "빈칸 " + s.coherence.path("blanks").asInt() + ", 경고 " + s.coherence.path("warnings").size();
            case "REPORT" -> s.reportPath;
            default -> "";
        };
    }

    private static String summary(String phase, JsonNode p) {
        return switch (phase) {
            case "INTENT" -> "유형 " + Json.strings(p, "changeTypes") + (p.path("infraComponents").size() > 0
                    ? " 구성요소 " + Json.strings(p, "infraComponents") : "") + (Json.text(p, "severity") != null ? " 심각도 " + Json.text(p, "severity") : "");
            case "TRACE" -> "영향 " + p.path("impacts").size() + "건, 제외 " + p.path("excluded").size() + "건";
            case "SCOPE" -> Json.text(p, "decision") + " " + Json.strings(p, "requirementIds");
            case "IMPROVE" -> "제안 " + p.path("suggestions").size() + "건";
            default -> "";
        };
    }

    // ------------------------------------------------------------------ 후보·근거 수준

    public static GraphQueries.IntentInput intentInput(JsonNode intent) {
        return new GraphQueries.IntentInput(Json.strings(intent, "changeTypes"), Json.strings(intent, "keywords"),
                Json.text(intent, "valueSet"), Json.text(intent, "policyConstant"));
    }

    /** 앱(정적 분석 그래프) + 인프라(운영 환경 구성 목록) 후보. */
    public List<GraphQueries.Candidate> allCandidates(JsonNode intent) {
        List<GraphQueries.Candidate> out = new ArrayList<>(queries().candidates(intentInput(intent)));
        out.addAll(infraQueries().candidates(intent));
        return out;
    }

    public ArrayNode candidatesJson(JsonNode intent) {
        ArrayNode arr = Json.arr();
        for (GraphQueries.Candidate c : allCandidates(intent)) {
            ObjectNode o = Json.obj();
            o.put("key", c.key);
            o.put("kind", c.kind());
            o.put("target", c.target());
            o.put("enforced", c.enforced);
            o.put("evidence", c.evidence);
            o.set("reasons", Json.valueToTree(c.reasons));
            arr.add(o);
        }
        return arr;
    }

    private static JsonNode normalizeTrace(JsonNode trace) {
        ObjectNode t = trace.deepCopy();
        for (JsonNode im : t.path("impacts")) {
            if (!im.has("newItem")) {
                ((ObjectNode) im).put("newItem", false);
            }
        }
        if (!t.has("excluded")) {
            t.set("excluded", Json.arr());
        }
        return t;
    }

    private ObjectNode evidenceLevels(Session s) {
        java.util.Set<String> graphKeys = new java.util.HashSet<>();
        if (s.candidates != null) {
            s.candidates.forEach(c -> graphKeys.add(c.path("key").asText()));
        }
        ObjectNode out = Json.obj();
        for (JsonNode im : s.trace.path("impacts")) {
            String k = Gates.key(im);
            String ev = Json.text(im, "evidence");
            String level;
            if (im.path("newItem").asBoolean(false)) {
                level = "NEW";
            } else if (ev == null || ev.isBlank()) {
                level = "L1";
            } else if (graphKeys.contains(k)) {
                level = "L3";
            } else {
                level = "L2";
            }
            out.put(k, level);
        }
        return out;
    }

    // ------------------------------------------------------------------ 저장

    private Path sessionFile(String id) {
        return workDir.resolve("sessions").resolve(id + ".json");
    }

    private void persist(Session s) {
        synchronized (fileLock) {
            Json.write(sessionFile(s.id), s);
            sessionStamp.put(s.id, stamp(sessionFile(s.id)));
        }
    }

    private static long stamp(Path f) {
        try {
            return Files.exists(f) ? Files.getLastModifiedTime(f).toMillis() : 0L;
        } catch (java.io.IOException e) {
            return 0L;
        }
    }

    public String status(Session s) {
        return s.phase;
    }

    public String report(String sessionId) {
        Session s = get(sessionId);
        if (!s.isComplete()) {
            throw new IllegalStateException("아직 완료되지 않은 세션입니다 (현재 " + s.phase + ")");
        }
        Path f = s.reportPath == null ? null : spec.root.resolve(s.reportPath).normalize();
        // 분석 파일에 적힌 경로를 그대로 믿지 않는다 — reports 폴더의 '<분석 번호>.md' 만 읽는다 (그 밖의 파일은 읽지 않고 다시 만든다)
        boolean ours = f != null && f.getFileName() != null && f.getFileName().toString().equals(s.id + ".md")
                && f.getParent() != null && f.getParent().getFileName() != null && f.getParent().getFileName().toString().equals("reports");
        if (!ours || !Files.exists(f)) {
            // 보고서 파일이 없는 세션(다른 PC에서 가져온 실제 AI 분석 기록 등)은 세션 내용으로 다시 만든다
            return new ReportWriter(index()).render(s, s.completedAt == null ? now() : s.completedAt);
        }
        return Files2.read(f);
    }

    public DecisionLog decisions() {
        return decisions;
    }

    /** AI 사용량 기록 (work/usage.jsonl) */
    public com.ripple.log.UsageLog usage() {
        return usage;
    }

    /** 지금 시각 글자 — 기록용 (엔진 시계 기준) */
    public String timestamp() {
        return now();
    }

    public Metrics metrics() {
        return metrics;
    }
}
