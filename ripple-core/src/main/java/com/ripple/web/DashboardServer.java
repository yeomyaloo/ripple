package com.ripple.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.api.ApiOrchestrator;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.graph.CodeGraph;
import com.ripple.harness.CandidateQuality;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * 대시보드 — JDK 내장 HTTP 서버 + 단일 HTML. 외부 라이브러리 없음, 127.0.0.1 에만 열린다.
 * 같은 엔진(RippleEngine)을 쓰므로 화면에서 실행한 분석도 채팅·API 모드와 같은 게이트·규칙을 거친다.
 */
public final class DashboardServer {
    private static final long MAX_UPLOAD = 5L * 1024 * 1024;

    private final RippleEngine engine;
    private HttpServer server;
    private CandidateQuality.Result qualityCache;

    public DashboardServer(RippleEngine engine) {
        this.engine = engine;
    }

    public int start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.createContext("/", this::handle);
        server.start();
        return server.getAddress().getPort();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    // ================================================================== 라우팅

    private void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        Map<String, String> q = query(ex.getRequestURI().getRawQuery());
        try {
            if ("GET".equals(method) && !path.startsWith("/api/")) {
                serveStatic(ex, path);
                return;
            }
            JsonNode body = switch (method + " " + path) {
                case "GET /api/overview" -> overview();
                case "GET /api/guide" -> guide();
                case "GET /api/crs" -> crs();
                case "GET /api/sessions" -> sessions(q.get("cr"));
                case "GET /api/session" -> session(required(q, "id"));
                case "GET /api/report" -> report(required(q, "id"));
                case "GET /api/metrics" -> metrics();
                case "GET /api/decisions" -> decisions(q.get("session"), parseInt(q.get("limit"), 300));
                case "POST /api/replay" -> replay(required(q, "cr"));
                case "POST /api/start" -> start(required(q, "cr"));
                case "POST /api/api-run" -> apiRun(required(q, "cr"));
                case "POST /api/upload" -> upload(ex, q.getOrDefault("name", "upload.xlsx"));
                case "POST /api/draft" -> draft(ex);
                default -> null;
            };
            if (body == null) {
                send(ex, 404, error("없는 경로: " + method + " " + path));
            } else {
                send(ex, 200, body);
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            send(ex, 400, error(e.getMessage()));
        } catch (Exception e) {
            send(ex, 500, error(e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
    }

    // ================================================================== 조회

    private JsonNode overview() {
        ObjectNode o = Json.obj();
        o.put("specHash", engine.spec.specHash);
        o.put("protocolVersion", Yaml.str(engine.spec.manifest, "protocolVersion"));
        o.put("project", Yaml.str(engine.spec.project, "name"));
        CodeGraph g = engine.graph();
        ObjectNode graph = o.putObject("graph");
        graph.put("classes", g.classes.size());
        graph.put("methods", g.methodCount());
        graph.put("calls", g.calls.size());
        graph.put("sql", g.sql.size());
        graph.put("templates", g.templates.size());
        graph.put("tables", g.tables.size());
        graph.put("valueSets", g.valueSets.size());
        graph.put("occurrences", g.occurrences.size());
        graph.put("buildMillis", g.buildMillis);
        ArrayNode vs = graph.putArray("valueSetList");
        g.valueSets.forEach(v -> vs.add(v.describe() + " " + v.values));
        o.put("artifacts", engine.index().summary());
        ArrayNode phases = o.putArray("phases");
        for (Map<String, Object> p : engine.spec.phases()) {
            ObjectNode po = phases.addObject();
            po.put("id", String.valueOf(p.get("id")));
            po.put("name", String.valueOf(p.get("name")));
            po.put("actor", String.valueOf(p.get("actor")));
            po.set("gates", Json.valueToTree(Yaml.strings(p, "gates")));
        }
        o.put("crCount", crIds().size());
        o.put("sessionCount", loadSessions().size());
        o.put("apiKey", System.getenv("ANTHROPIC_API_KEY") != null && !System.getenv("ANTHROPIC_API_KEY").isBlank());
        return o;
    }

    /** 하네스 지침 — 원칙, 단계별 지시문·게이트, 게이트 설명, 위험도·소요 규칙, 도구 목록. 모두 ripple-spec 원본 그대로. */
    private JsonNode guide() {
        ObjectNode o = Json.obj();
        o.put("specHash", engine.spec.specHash);
        o.put("systemPrompt", engine.spec.prompts.get("system"));
        ArrayNode principles = o.putArray("principles");
        for (String[] p : PRINCIPLES) {
            ObjectNode po = principles.addObject();
            po.put("title", p[0]);
            po.put("how", p[1]);
        }
        ArrayNode phases = o.putArray("phases");
        for (Map<String, Object> p : engine.spec.phases()) {
            String id = String.valueOf(p.get("id"));
            ObjectNode po = phases.addObject();
            po.put("id", id);
            po.put("name", String.valueOf(p.get("name")));
            po.put("actor", String.valueOf(p.get("actor")));
            po.put("output", String.valueOf(p.get("output")));
            po.set("gates", Json.valueToTree(Yaml.strings(p, "gates")));
            po.set("tools", Json.valueToTree(Yaml.strings(p, "tools")));
            String rules = Yaml.str(p, "rules");
            if (rules != null) {
                po.put("rules", rules);
            }
            String prompt = engine.spec.promptFor(id);
            if (prompt != null) {
                po.put("prompt", prompt);
            }
        }
        ObjectNode gates = o.putObject("gates");
        GATES.forEach(gates::put);
        o.set("changeTypes", Json.valueToTree(Yaml.map(engine.spec.taxonomy, "changeTypes")));
        o.set("scopeDecisions", Json.valueToTree(Yaml.map(engine.spec.taxonomy, "scopeDecisions")));
        o.set("riskRules", Json.valueToTree(engine.spec.riskRules));
        o.set("effortReference", Json.valueToTree(engine.spec.effortReference));
        ArrayNode tools = o.putArray("tools");
        for (Object t : Yaml.list(engine.spec.tools, "tools")) {
            ObjectNode to = tools.addObject();
            to.put("name", Yaml.str(t, "name"));
            to.put("description", Yaml.str(t, "description"));
        }
        return o;
    }

    private static final String[][] PRINCIPLES = {
        {"LLM 은 판단, 숫자는 코드", "의도 해석·영향 추적·범위 판정·개선 의견만 에이전트. 위험도·소요·산출물 매핑은 하네스 규칙이 계산"},
        {"근거 없는 결과 금지", "영향 항목마다 파일:줄 근거(실존 검사), 범위 판정은 요구사항 원문 인용(글자 일치 검사)"},
        {"순서·검증은 구조로 강제", "프롬프트 당부가 아니라 상태머신·게이트로 — 순서 위반·하네스 단계 제출·누락은 거부되고 사유가 돌아간다"},
        {"모드가 달라도 같은 동작", "채팅(MCP)·API·대시보드가 같은 스펙(ripple-spec)·같은 엔진·같은 도구 구현을 쓰고 스펙 지문을 기록"},
        {"모르면 [확인 필요]", "지어내지 않고 빈칸으로 남겨 개수를 지표화. 단가·총액은 담당자가 확정"},
        {"모든 결정은 기록", "접수·제출·거부·계산을 decisions.tsv(append-only)·저널·지표에 남겨 피드백 원천으로"},
    };

    private static final Map<String, String> GATES = new LinkedHashMap<>();

    static {
        GATES.put("CR_TEMPLATE", "CR 양식 — 필수 항목, 번호·날짜 형식, 긴급도 허용 값, 길이");
        GATES.put("SCHEMA", "제출 형식(analysis.schema.json) — 필수 필드, 허용 코드값(taxonomy)");
        GATES.put("TARGET_EXISTS", "영향 대상 실존 — 파일·SQL(Mapper.id)·화면ID·테이블·공통코드. 새로 만드는 것은 newItem");
        GATES.put("EVIDENCE_EXISTS", "기존 대상은 근거(파일:줄) 필수");
        GATES.put("EVIDENCE_VALID", "근거 파일 실존·줄 번호 범위, 소스 항목은 같은 파일의 줄");
        GATES.put("CANDIDATE_COVERAGE", "그래프 필수 후보는 impacts 에 넣거나 excluded 에 제외 사유 — 누락 방지");
        GATES.put("REQUIREMENT_EXISTS", "요구사항 ID 가 기준선에 존재");
        GATES.put("QUOTE_MATCH", "요구사항 원문 인용이 글자 그대로 일치, 범위 내·변경 판정은 인용 1건 이상");
        GATES.put("KNOWLEDGE_QUOTE", "지식 문서 인용(knowledgeRefs) — 승인 문서, 실제 줄, 원문 글자 그대로 일치");
        GATES.put("ORDER", "단계 순서 — 현재 단계만 제출 가능, 하네스 단계는 에이전트 제출 불가");
    }

    private JsonNode crs() {
        Map<String, Session> latest = latestCompletedByCr();
        Map<String, Session> running = new LinkedHashMap<>();
        for (Session s : loadSessions()) {
            if (!s.isComplete() && !"verify".equals(s.mode)) {
                running.putIfAbsent(s.crId, s);
            }
        }
        ArrayNode arr = Json.arr();
        for (String id : crIds()) {
            JsonNode cr = Json.read(engine.spec.crPath("cases").resolve(id + ".json"));
            ObjectNode o = arr.addObject();
            o.put("crId", id);
            o.put("title", Json.text(cr, "title"));
            o.put("department", Json.text(cr, "department"));
            o.put("urgency", Json.text(cr, "urgency"));
            o.put("requestDate", Json.text(cr, "requestDate"));
            o.put("content", Json.text(cr, "content"));
            o.put("hasGold", Files.exists(engine.spec.crPath("gold").resolve(id + ".json")));
            Session s = latest.get(id);
            if (s != null) {
                o.set("latest", summary(s));
            }
            Session r = running.get(id);
            if (r != null && (s == null || r.createdAt.compareTo(s.createdAt) >= 0)) {
                o.set("running", summary(r));
            }
        }
        // 업로드 등으로 만든, 케이스 폴더에 없는 CR 의 세션
        for (Map.Entry<String, Session> e : latest.entrySet()) {
            if (!crIds().contains(e.getKey())) {
                ObjectNode o = arr.addObject();
                o.put("crId", e.getKey());
                o.put("title", Json.text(e.getValue().cr, "title"));
                o.put("department", Json.text(e.getValue().cr, "department"));
                o.put("urgency", Json.text(e.getValue().cr, "urgency"));
                o.put("hasGold", false);
                o.set("latest", summary(e.getValue()));
            }
        }
        return arr;
    }

    private JsonNode sessions(String crFilter) {
        ArrayNode arr = Json.arr();
        for (Session s : loadSessions()) {
            if (crFilter == null || crFilter.equals(s.crId)) {
                arr.add(summary(s));
            }
        }
        return arr;
    }

    private JsonNode session(String id) {
        Session s = engine.get(id);
        ObjectNode o = (ObjectNode) Json.valueToTree(s);
        o.set("phases", overview().get("phases"));
        return o;
    }

    private JsonNode report(String id) {
        ObjectNode o = Json.obj();
        o.put("sessionId", id);
        o.put("markdown", engine.report(id));
        return o;
    }

    private JsonNode metrics() {
        ObjectNode o = Json.obj();
        CandidateQuality.Result q = quality();
        ObjectNode cq = o.putObject("candidates");
        cq.put("recall", round(q.recall()));
        cq.put("inCandidates", q.inCandidates());
        cq.put("goldTotal", q.goldTotal());
        cq.put("enforcedPrecision", round(q.enforcedPrecision()));
        cq.put("enforcedHit", q.enforcedHit());
        cq.put("enforcedTotal", q.enforcedTotal());
        cq.put("enforcedCatchRatio", round(q.enforcedCatchRatio()));
        ArrayNode rows = cq.putArray("rows");
        q.rows().forEach(r -> rows.add(Json.valueToTree(r)));

        Map<String, Session> latest = latestCompletedByCr();
        ArrayNode perCr = o.putArray("perCr");
        int evaluated = 0;
        int riskMatch = 0;
        int scopeMatch = 0;
        int tp = 0;
        int fp = 0;
        int fn = 0;
        int rejections = 0;
        long duration = 0;
        int l3 = 0;
        int existing = 0;
        for (Session s : latest.values()) {
            rejections += s.totalRejections();
            duration += s.durationMillis;
            var it = s.evidenceLevels == null ? null : s.evidenceLevels.fields();
            while (it != null && it.hasNext()) {
                String lv = it.next().getValue().asText();
                if (!"NEW".equals(lv)) {
                    existing++;
                    if ("L3".equals(lv)) {
                        l3++;
                    }
                }
            }
            if (s.accuracy == null) {
                continue;
            }
            evaluated++;
            JsonNode a = s.accuracy;
            riskMatch += a.path("riskMatch").asBoolean() ? 1 : 0;
            scopeMatch += a.path("scopeMatch").asBoolean() ? 1 : 0;
            tp += a.path("artifactTp").asInt();
            fp += a.path("artifactFp").asInt();
            fn += a.path("artifactFn").asInt();
            ObjectNode r = perCr.addObject();
            r.put("crId", s.crId);
            r.put("sessionId", s.id);
            r.put("mode", s.mode);
            r.put("ruleRisk", s.risk.path("level").asText());
            r.put("ruleScore", s.risk.path("score").asInt());
            r.put("goldRisk", a.path("goldRisk").asText());
            r.put("riskMatch", a.path("riskMatch").asBoolean());
            r.put("scope", Json.text(s.scope, "decision"));
            r.put("scopeMatch", a.path("scopeMatch").asBoolean());
            r.put("impactPrecision", a.path("impactPrecision").asDouble());
            r.put("impactRecall", a.path("impactRecall").asDouble());
            r.put("artifactTp", a.path("artifactTp").asInt());
            r.put("artifactFp", a.path("artifactFp").asInt());
            r.put("artifactFn", a.path("artifactFn").asInt());
            r.put("effortMin", s.effort.path("min").asDouble());
            r.put("effortMax", s.effort.path("max").asDouble());
            r.put("rejections", s.totalRejections());
        }
        ObjectNode sum = o.putObject("summary");
        sum.put("evaluated", evaluated);
        sum.put("riskMatch", riskMatch);
        sum.put("scopeMatch", scopeMatch);
        sum.put("artifactPrecision", tp + fp == 0 ? 0 : round(tp * 1.0 / (tp + fp)));
        sum.put("artifactRecall", tp + fn == 0 ? 0 : round(tp * 1.0 / (tp + fn)));
        sum.put("sessions", latest.size());
        sum.put("avgRejections", latest.isEmpty() ? 0 : round(rejections * 1.0 / latest.size()));
        sum.put("avgDurationMs", latest.isEmpty() ? 0 : duration / latest.size());
        sum.put("graphConfirmedRatio", existing == 0 ? 0 : round(l3 * 1.0 / existing));
        return o;
    }

    private JsonNode decisions(String sessionFilter, int limit) {
        Path f = engine.decisions().file();
        ArrayNode arr = Json.arr();
        if (!Files.exists(f)) {
            return arr;
        }
        List<String> lines = Files2.lines(f);
        List<ObjectNode> rows = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String[] c = lines.get(i).split("\t", -1);
            if (c.length < 7 || (sessionFilter != null && !sessionFilter.equals(c[1]))) {
                continue;
            }
            ObjectNode o = Json.obj();
            o.put("ts", c[0]);
            o.put("session", c[1]);
            o.put("phase", c[2]);
            o.put("decision", c[3]);
            o.put("why", c[4]);
            o.put("evidence", c[5]);
            o.put("result", c[6]);
            rows.add(o);
        }
        int from = Math.max(0, rows.size() - limit);
        for (int i = rows.size() - 1; i >= from; i--) {
            arr.add(rows.get(i));
        }
        return arr;
    }

    // ================================================================== 실행

    private JsonNode replay(String cr) {
        List<String> ids = "all".equals(cr) ? goldIds() : List.of(cr);
        ArrayNode arr = Json.arr();
        for (String id : ids) {
            arr.add(summary(Replayer.replay(engine, id, "dashboard")));
        }
        ObjectNode o = Json.obj();
        o.put("count", arr.size());
        o.set("sessions", arr);
        return o;
    }

    private JsonNode start(String cr) {
        Session s = engine.start(resolveCr(cr), "dashboard");
        ObjectNode o = summary(s);
        o.put("next", "채팅 모드(Claude)에서 이 세션 ID 로 ripple_get_status → 단계별 ripple_submit 을 이어 가세요");
        o.put("chatPrompt", com.ripple.mcp.McpServer.startPrompt(cr.matches("CR-\\d{3}") ? cr : Json.text(s.cr, "content")));
        o.put("continuePrompt", continuePrompt(s));
        return o;
    }

    /** 자유 문장 접수 — {"text": "...", "department"?: ..., ...} → 요청서 초안 + 세션 시작 + Claude 에 붙여넣을 문구. */
    private JsonNode draft(HttpExchange ex) throws IOException {
        byte[] data;
        try (InputStream in = ex.getRequestBody()) {
            data = in.readNBytes(64 * 1024 + 1);
        }
        if (data.length > 64 * 1024) {
            throw new IllegalArgumentException("요청 내용이 너무 깁니다 (최대 64KB)");
        }
        JsonNode body = Json.MAPPER.readTree(data.length == 0 ? "{}".getBytes() : data);
        Map<String, String> hints = new LinkedHashMap<>();
        for (String k : List.of("title", "department", "requester", "desiredDate", "urgency", "reason")) {
            if (Json.text(body, k) != null) {
                hints.put(k, Json.text(body, k));
            }
        }
        Session s = engine.startFromText(Json.text(body, "text"), hints, "dashboard");
        ObjectNode o = summary(s);
        o.set("cr", s.cr);
        o.put("instruction", s.prompts.get(s.phase));
        o.put("continuePrompt", continuePrompt(s));
        return o;
    }

    /** 이미 시작한 세션을 Claude(채팅 모드)에서 이어 가는 문구. */
    private static String continuePrompt(Session s) {
        return "리플(ripple MCP) 세션 " + s.id + " 을 이어서 분석해 줘. ripple_get_status(sessionId=\"" + s.id
                + "\") 의 instruction 대로 단계별 ripple_submit 하고, 거부되면 사유대로 고쳐 다시 내. "
                + "끝나면 ripple_get_report 로 분석서를 받아 영향 범위·계약 범위·위험도·참고 소요·확인 필요 사항을 요약해 줘.";
    }

    private JsonNode apiRun(String cr) throws Exception {
        JsonNode run = new ApiOrchestrator(engine).run(resolveCr(cr));
        return run;
    }

    private JsonNode upload(HttpExchange ex, String name) throws IOException {
        String safe = Path.of(name).getFileName().toString().replaceAll("[^A-Za-z0-9가-힣._-]", "_");
        if (!safe.toLowerCase().endsWith(".xlsx") && !safe.toLowerCase().endsWith(".json")) {
            throw new IllegalArgumentException("xlsx 또는 json 파일만 올릴 수 있습니다");
        }
        byte[] data;
        try (InputStream in = ex.getRequestBody()) {
            data = in.readNBytes((int) MAX_UPLOAD + 1);
        }
        if (data.length > MAX_UPLOAD) {
            throw new IllegalArgumentException("파일이 너무 큽니다 (최대 5MB)");
        }
        Path dir = engine.workDir.resolve("uploads");
        Files.createDirectories(dir);
        Path file = dir.resolve(System.currentTimeMillis() + "-" + safe);
        Files.write(file, data);
        JsonNode cr = engine.crValidator().load(file.toString());
        List<String> errors = engine.crValidator().validate(cr);
        ObjectNode o = Json.obj();
        o.put("file", Files2.slash(file.toAbsolutePath()));
        o.set("cr", cr);
        o.set("errors", Json.valueToTree(errors));
        o.put("valid", errors.isEmpty());
        String id = Json.text(cr, "crId");
        o.put("hasGold", id != null && Files.exists(engine.spec.crPath("gold").resolve(id + ".json")));
        return o;
    }

    /** CR 번호 또는 업로드 파일 경로(work/uploads 안만 허용). */
    private String resolveCr(String cr) {
        if (cr.matches("CR-\\d{3}")) {
            return cr;
        }
        Path p = Path.of(cr).toAbsolutePath().normalize();
        Path uploads = engine.workDir.resolve("uploads").toAbsolutePath().normalize();
        if (!p.startsWith(uploads) || !Files.isRegularFile(p)) {
            throw new IllegalArgumentException("CR 번호(CR-001) 또는 업로드한 파일만 실행할 수 있습니다");
        }
        return p.toString();
    }

    // ================================================================== 공용

    private CandidateQuality.Result quality() {
        if (qualityCache == null) {
            qualityCache = CandidateQuality.compute(engine, goldIds());
        }
        return qualityCache;
    }

    private ObjectNode summary(Session s) {
        ObjectNode o = Json.obj();
        o.put("sessionId", s.id);
        o.put("crId", s.crId);
        o.put("title", Json.text(s.cr, "title"));
        o.put("mode", s.mode);
        o.put("phase", s.phase);
        o.put("createdAt", s.createdAt);
        o.put("completed", s.isComplete());
        o.put("submissions", s.submissions);
        o.put("rejections", s.totalRejections());
        if (s.scope != null) {
            o.put("scope", Json.text(s.scope, "decision"));
        }
        if (s.risk != null) {
            o.put("risk", s.risk.path("level").asText());
            o.put("riskScore", s.risk.path("score").asInt());
        }
        if (s.effort != null) {
            o.put("effortMin", s.effort.path("min").asDouble());
            o.put("effortMax", s.effort.path("max").asDouble());
        }
        if (s.trace != null) {
            o.put("impacts", s.trace.path("impacts").size());
        }
        if (s.coherence != null) {
            o.put("warnings", s.coherence.path("warnings").size());
            o.put("blanks", s.coherence.path("blanks").asInt());
        }
        return o;
    }

    private List<Session> loadSessions() {
        Path dir = engine.workDir.resolve("sessions");
        List<Session> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".json")).toList()) {
                try {
                    out.add(engine.get(p.getFileName().toString().replace(".json", "")));
                } catch (RuntimeException e) {
                    // 손상된 세션 파일은 건너뛴다
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        out.sort(Comparator.comparing((Session x) -> x.createdAt == null ? "" : x.createdAt).thenComparing(x -> x.id).reversed());
        return out;
    }

    private Map<String, Session> latestCompletedByCr() {
        Map<String, Session> m = new LinkedHashMap<>();
        for (Session s : loadSessions()) {
            if (s.isComplete() && !"verify".equals(s.mode)) {
                m.putIfAbsent(s.crId, s);
            }
        }
        return m;
    }

    private List<String> crIds() {
        return list(engine.spec.crPath("cases"));
    }

    private List<String> goldIds() {
        return list(engine.spec.crPath("gold"));
    }

    private static List<String> list(Path dir) {
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.matches("CR-\\d{3}\\.json"))
                    .map(n -> n.replace(".json", "")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static int parseInt(String s, int def) {
        try {
            return s == null ? def : Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static String required(Map<String, String> q, String k) {
        String v = q.get(k);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("필수 파라미터 누락: " + k);
        }
        return v;
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> m = new LinkedHashMap<>();
        if (raw == null) {
            return m;
        }
        for (String kv : raw.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) {
                m.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8),
                        URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
            }
        }
        return m;
    }

    private static ObjectNode error(String msg) {
        ObjectNode o = Json.obj();
        o.put("error", msg == null ? "알 수 없는 오류" : msg);
        return o;
    }

    private static void send(HttpExchange ex, int status, JsonNode body) throws IOException {
        byte[] b = Json.compact(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    /**
     * ripple-web 빌드 결과(클래스패스 /web/)를 내려준다. 없는 경로는 index.html (SPA).
     * 개발 중에는 ripple-web 에서 `npm run dev` (Vite 가 /api 를 이 서버로 프록시).
     */
    private static void serveStatic(HttpExchange ex, String path) throws IOException {
        String p = path.equals("/") || path.contains("..") ? "/index.html" : path;
        String res = "/web" + p;
        if (DashboardServer.class.getResource(res) == null) {
            res = "/web/index.html";
        }
        sendResource(ex, res, contentType(res));
    }

    private static String contentType(String res) {
        String r = res.toLowerCase();
        if (r.endsWith(".html")) {
            return "text/html; charset=utf-8";
        }
        if (r.endsWith(".js")) {
            return "text/javascript; charset=utf-8";
        }
        if (r.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (r.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (r.endsWith(".png")) {
            return "image/png";
        }
        if (r.endsWith(".ico")) {
            return "image/x-icon";
        }
        return "application/octet-stream";
    }

    private static void sendResource(HttpExchange ex, String res, String type) throws IOException {
        try (InputStream in = DashboardServer.class.getResourceAsStream(res)) {
            if (in == null) {
                byte[] b = ("<!doctype html><meta charset=utf-8><title>Ripple</title><body style='font-family:sans-serif;padding:24px'>"
                        + "<h1>화면 빌드가 없습니다</h1><p>ripple-web 에서 <code>npm install &amp;&amp; npm run build</code> 후 "
                        + "ripple-core 를 다시 빌드하세요. API 는 <a href='/api/overview'>/api/overview</a> 에서 동작 중입니다.</p>")
                        .getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
                ex.sendResponseHeaders(200, b.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(b);
                }
                return;
            }
            byte[] b = in.readAllBytes();
            ex.getResponseHeaders().set("Content-Type", type);
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(b);
            }
        }
    }
}
