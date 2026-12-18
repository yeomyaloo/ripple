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
import com.ripple.harness.ClientReport;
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

    // 화면에서 프로젝트를 바꾸면 통째로 갈아 끼운다 (혼자 쓰는 로컬 도구 — 한 번에 한 프로젝트)
    private volatile RippleEngine engine;
    private volatile KnowledgeApi knowledge;
    private HttpServer server;
    private CandidateQuality.Result qualityCache;

    public DashboardServer(RippleEngine engine) {
        this.engine = engine;
        this.knowledge = new KnowledgeApi(engine);
    }

    private static final JsonNode NO_BODY = Json.obj();
    private int port;

    public int start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.createContext("/", this::handle);
        server.start();
        this.port = server.getAddress().getPort();
        return this.port;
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
        try {
            guard(ex, method, path);
            Map<String, String> q = query(ex.getRequestURI().getRawQuery());
            if ("GET".equals(method) && !path.startsWith("/api/")) {
                serveStatic(ex, path);
                return;
            }
            JsonNode body = switch (method + " " + path) {
                case "GET /api/overview" -> overview();
                case "GET /api/projects" -> projects();
                case "POST /api/project" -> switchProject(required(q, "root"));
                case "POST /api/project/remove" -> forgetProject(required(q, "root"));
                case "POST /api/project/create" -> createProject(required(q, "root"), required(q, "name"), required(q, "source"), q.get("contract"));
                case "GET /api/baseline" -> com.ripple.index.BaselineArtifacts.status(engine.spec, engine.index());
                case "POST /api/baseline" -> baselineAdd(ex, required(q, "key"), required(q, "name"));
                case "GET /api/baseline/form" -> {
                    String key = required(q, "key");
                    sendFile(ex, com.ripple.index.BaselineArtifacts.form(key), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            com.ripple.index.BaselineArtifacts.kind(key).label().replaceAll("[ ()]+", "_").replaceAll("_$", "") + "_양식.xlsx");
                    yield NO_BODY;
                }
                case "GET /api/guide" -> guide();
                case "GET /api/crs" -> crs();
                case "GET /api/sessions" -> sessions(q.get("cr"));
                case "GET /api/session" -> session(required(q, "id"));
                case "GET /api/report" -> report(required(q, "id"));
                case "GET /api/metrics" -> metrics();
                case "GET /api/experiment" -> experiment();
                case "GET /api/ai-runs" -> aiRuns();
                case "GET /api/decisions" -> decisions(q.get("session"), parseInt(q.get("limit"), 300));
                case "POST /api/replay" -> replay(required(q, "cr"));
                case "POST /api/start" -> start(required(q, "cr"));
                case "POST /api/api-run" -> apiRun(required(q, "cr"));
                case "POST /api/upload" -> upload(ex, q.getOrDefault("name", "upload.xlsx"));
                case "POST /api/template" -> templateAdd(ex, required(q, "name"), q.get("type"));
                case "GET /api/templates" -> templates();
                case "POST /api/draft" -> draft(ex);
                case "POST /api/review" -> review(ex, required(q, "id"));
                case "GET /api/client-report" -> clientReport(required(q, "id"), "1".equals(q.get("detail")));
                case "GET /api/export/xlsx" -> {
                    exportXlsx(ex, required(q, "id"), "1".equals(q.get("detail")), section(q));
                    yield NO_BODY;
                }
                case "GET /api/usage" -> engine.usage().summary(engine.get(required(q, "id")).id);
                case "GET /api/deliverables" -> deliverables(required(q, "id"));
                case "GET /api/link" -> com.ripple.deliverable.Linkage.plan(engine, engine.get(required(q, "id")));
                case "POST /api/link/apply" -> com.ripple.deliverable.Linkage.apply(engine, engine.get(required(q, "id")),
                        new java.util.LinkedHashSet<>(List.of(required(q, "scope").split("\\s*,\\s*"))), nowText());
                case "GET /api/catalog" -> com.ripple.deliverable.Catalog.build(engine, engine.get(required(q, "id")));
                case "GET /api/rules" -> com.ripple.spec.RulesEditor.view(engine.spec);
                case "POST /api/rules" -> rulesSave(ex);
                case "GET /api/design" -> new com.ripple.deliverable.DesignStore(engine.workDir).view(engine.get(required(q, "id")));
                case "POST /api/design" -> designAdd(ex, required(q, "id"));
                case "GET /api/test/run" -> testStatus(required(q, "id"));
                case "POST /api/test/kit" -> testKit(ex, required(q, "id"), q.get("baseUrl"));
                case "POST /api/test/spec" -> testSpec(ex, required(q, "id"));
                case "POST /api/test/run" -> testRun(ex, required(q, "id"), q.getOrDefault("step", "run"), q.get("baseUrl"), q.get("tester"));
                case "GET /api/export/test-result" -> {
                    exportTestResult(ex, required(q, "id"));
                    yield NO_BODY;
                }
                case "GET /api/export/deliverable" -> {
                    exportDeliverable(ex, required(q, "id"), required(q, "type"), q.getOrDefault("format", "xlsx"));
                    yield NO_BODY;
                }
                case "GET /api/export/log" -> {
                    exportLog(ex, required(q, "id"));
                    yield NO_BODY;
                }
                case "GET /api/knowledge" -> knowledge.list();
                case "GET /api/knowledge/doc" -> knowledge.doc(required(q, "id"));
                case "GET /api/knowledge/search" -> knowledge.search(q.get("q"), q.get("type"), parseInt(q.get("k"), 8));
                case "POST /api/knowledge/ingest" -> knowledge.ingest(required(q, "name"), readBody(ex, com.ripple.ingest.DocParser.MAX_BYTES),
                        q.getOrDefault("type", "doc"), "1".equals(q.get("approve")), q.get("title"));
                case "POST /api/knowledge/status" -> knowledge.setStatus(required(q, "id"), required(q, "status"));
                case "POST /api/knowledge/remove" -> knowledge.remove(required(q, "id"));
                case "GET /api/knowledge/original" -> {
                    Path f = engine.ingestor().original(required(q, "id"));
                    if (f == null) {
                        throw new IllegalArgumentException("원본 파일이 이 컴퓨터에 없습니다 (다른 곳에서 올렸거나 작업 폴더를 지움)");
                    }
                    String n = f.getFileName().toString();
                    sendFile(ex, Files.readAllBytes(f), "application/octet-stream", n.substring(n.indexOf("__") + 2));
                    yield NO_BODY;
                }
                case "GET /api/export/pdf" -> {
                    exportPdf(ex, required(q, "id"), "1".equals(q.get("detail")), section(q));
                    yield NO_BODY;
                }
                default -> null;
            };
            if (body == NO_BODY) {
                return;
            }
            if (body == null) {
                send(ex, 404, error("없는 경로: " + method + " " + path));
            } else {
                send(ex, 200, body);
            }
        } catch (SecurityException e) {
            send(ex, 403, error(e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            send(ex, 400, error(e.getMessage()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            // 보낸 쪽 잘못 — 서버 고장(500)이 아니다. 라이브러리의 긴 영어 문구는 보이지 않는다
            send(ex, 400, error("보낸 내용을 읽지 못했습니다 — JSON 형식이 아닙니다"
                    + (e.getLocation() == null ? "" : " (" + e.getLocation().getLineNr() + "번째 줄 " + e.getLocation().getColumnNr() + "번째 글자 근처)")));
        } catch (Exception e) {
            Throwable c = e instanceof UncheckedIOException && e.getCause() != null ? e.getCause() : e;
            if (c instanceof java.util.zip.ZipException) {
                send(ex, 400, error("파일을 열지 못했습니다 — 엑셀(.xlsx)·워드(.docx) 파일이 아니거나 손상됐습니다"));
            } else {
                send(ex, 500, error("리플 안에서 문제가 생겼습니다 (" + c.getClass().getSimpleName() + ": " + c.getMessage() + ") — 같은 일이 되풀이되면 대시보드를 다시 켜 보세요"));
            }
        }
    }

    // ================================================================== 조회

    // ================================================================== 프로젝트

    /** 이 PC 에서 열어 본 프로젝트 폴더 목록 — 사용자 폴더의 .ripple/projects.json (프로젝트 저장소에는 아무것도 쓰지 않는다). */
    private static Path projectsFile() {
        return Path.of(System.getProperty("ripple.home", System.getProperty("user.home"))).resolve(".ripple").resolve("projects.json");
    }

    private static List<String> knownProjects() {
        List<String> out = new ArrayList<>();
        Path f = projectsFile();
        if (Files.exists(f)) {
            try {
                Json.read(f).forEach(n -> out.add(n.asText()));
            } catch (RuntimeException e) {
                // 깨진 목록은 덮어쓰기 전에 옆에 남겨 둔다 (열어 본 폴더 이름을 되살릴 수 있게)
                try {
                    Files.copy(f, f.resolveSibling("projects.json.broken"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignore) {
                    // 남기지 못해도 목록은 다시 만든다
                }
            }
        }
        return out;
    }

    private static void saveProjects(List<String> roots) throws IOException {
        Path f = projectsFile();
        Files2.write(f, Json.pretty(Json.valueToTree(roots)));
    }

    private JsonNode projects() {
        ObjectNode o = Json.obj();
        String current = engine.spec.root.toString();
        o.put("current", current);
        o.put("currentName", Yaml.str(engine.spec.project, "name"));
        ArrayNode a = o.putArray("projects");
        List<String> roots = knownProjects();
        if (!roots.contains(current)) {
            roots.add(0, current);
        }
        for (String r : roots) {
            ObjectNode p = a.addObject();
            p.put("root", r);
            p.put("current", r.equals(current));
            Path py = Path.of(r).resolve("ripple-spec").resolve("project.yaml");
            boolean ok = Files.isRegularFile(py);
            p.put("ok", ok);
            String name = null;
            if (ok) {
                try {
                    name = Yaml.str(Yaml.read(py), "name");
                } catch (RuntimeException e) {
                    p.put("ok", false);
                }
            }
            p.put("name", name == null || name.isBlank() ? Path.of(r).getFileName().toString() : name);
        }
        return o;
    }

    /**
     * 다른 프로젝트 폴더로 바꾼다. 리플 설정(ripple-spec)이 있는 폴더만 된다 — 없는 폴더는 이유를 알려 주고 바꾸지 않는다.
     * 분석·산출물·템플릿·지식 문서는 모두 그 폴더의 것이 된다.
     */
    private synchronized JsonNode switchProject(String rootText) throws IOException {
        Path root = Path.of(rootText.strip().replace("\"", "")).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IllegalArgumentException("폴더가 없습니다: " + root);
        }
        if (!Files.isDirectory(root.resolve("ripple-spec"))) {
            throw new IllegalArgumentException("리플 프로젝트 폴더가 아닙니다 — " + root + " 에 ripple-spec 폴더(분석 설정)가 없습니다. "
                    + "처음 쓰는 프로젝트면 아래 '새 프로젝트 만들기' 로 만드세요");
        }
        RippleEngine next = new RippleEngine(new com.ripple.spec.Spec(root));   // 설정이 잘못됐으면 여기서 이유와 함께 실패하고, 지금 프로젝트는 그대로다
        next.index();
        this.engine = next;
        this.knowledge = new KnowledgeApi(next);
        this.qualityCache = null;
        List<String> roots = knownProjects();
        roots.remove(next.spec.root.toString());
        roots.add(0, next.spec.root.toString());
        saveProjects(roots);
        return projects();
    }

    /**
     * 새 프로젝트를 만들고 그 프로젝트로 바꾼다. 설정을 놓고 소스 폴더를 살펴 project.yaml 을 쓴다 —
     * 기준 산출물은 만들어 내지 않고, 무엇이 아직 없는지 돌려준다.
     */
    private synchronized JsonNode createProject(String rootText, String name, String source, String contract) throws IOException {
        Path root = Path.of(rootText.strip().replace("\"", "")).toAbsolutePath().normalize();
        com.ripple.spec.ProjectSetup.Result r = com.ripple.spec.ProjectSetup.create(root, name, source, contract, null);
        ObjectNode o = (ObjectNode) switchProject(r.root().toString());
        ObjectNode c = o.putObject("created");
        c.put("root", r.root().toString());
        c.put("name", r.name());
        c.set("found", Json.valueToTree(r.found()));
        c.set("missing", Json.valueToTree(r.missing()));
        return o;
    }

    /**
     * 기준 산출물 하나를 올린다 — 열 이름으로 맞춰 읽고 그 자리에 둔 뒤, 프로젝트를 다시 읽는다.
     * 이미 끝낸 분석은 바뀌지 않는다 (다시 분석해야 새 기준으로 판정한다).
     */
    private synchronized JsonNode baselineAdd(HttpExchange ex, String key, String name) throws IOException {
        byte[] data = readBody(ex, MAX_UPLOAD);
        String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        ObjectNode r = com.ripple.index.BaselineArtifacts.add(engine.spec, key, name, data, stamp);
        RippleEngine next = new RippleEngine(new com.ripple.spec.Spec(engine.spec.root), engine.workDir, java.time.Clock.system(java.time.ZoneId.of("Asia/Seoul")));
        next.index();
        this.engine = next;
        this.knowledge = new KnowledgeApi(next);
        this.qualityCache = null;
        r.set("status", com.ripple.index.BaselineArtifacts.status(next.spec, next.index()));
        return r;
    }

    /** 목록에서만 뺀다 — 폴더는 건드리지 않는다. 지금 열린 프로젝트는 뺄 수 없다. */
    private synchronized JsonNode forgetProject(String rootText) throws IOException {
        if (rootText.equals(engine.spec.root.toString())) {
            throw new IllegalArgumentException("지금 열린 프로젝트는 목록에서 뺄 수 없습니다");
        }
        List<String> roots = knownProjects();
        roots.remove(rootText);
        saveProjects(roots);
        return projects();
    }

    /** 읽지 못한 분석 파일 이름 — 말없이 사라지지 않게 화면에 알린다. */
    private List<String> brokenSessions() {
        List<String> out = new ArrayList<>();
        Path dir = engine.workDir.resolve("sessions");
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".json")).sorted().toList()) {
                try {
                    engine.get(p.getFileName().toString().replace(".json", ""));
                } catch (RippleEngine.BrokenSession e) {
                    out.add(p.getFileName().toString());
                } catch (RuntimeException e) {
                    // 분석 파일이 아닌 것
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    private JsonNode overview() {
        ObjectNode o = Json.obj();
        o.set("brokenSessions", Json.valueToTree(brokenSessions()));
        o.put("sessionsDir", engine.workDir.resolve("sessions").toString());
        o.put("root", engine.spec.root.toString());
        o.put("specHash", engine.spec.specHash);
        o.put("root", engine.spec.root.toString());   // 채팅(MCP)이 같은 폴더의 대시보드가 이미 켜져 있는지 알아보는 데 씀
        o.put("protocolVersion", Yaml.str(engine.spec.manifest, "protocolVersion"));
        o.put("project", Yaml.str(engine.spec.project, "name"));
        String ctype = System.getProperty("ripple.contract", System.getenv().getOrDefault("RIPPLE_CONTRACT",
                Yaml.str(Yaml.map(engine.spec.project, "contract"), "type")));
        o.put("contractType", "FIXED".equalsIgnoreCase(ctype) ? "FIXED" : "CHANGE_ORDER");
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
            Object rulesObj = p.get("rules");
            if (rulesObj != null) {
                po.put("rules", rulesObj instanceof java.util.List<?> l
                        ? String.join(", ", l.stream().map(String::valueOf).toList()) : String.valueOf(rulesObj));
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
        {"AI 는 판단만, 숫자는 리플이", "무엇을 바꾸려는지·어디가 바뀌는지·무상인지 유상인지는 AI 가 판단하고, 위험도·공수·고칠 문서는 정해진 규칙으로 리플이 계산합니다"},
        {"근거 없는 결론은 받지 않음", "바꿀 곳마다 소스 위치(파일·줄)가 실제로 있는지, 계약 요구사항 인용이 원문과 똑같은지 리플이 확인합니다"},
        {"순서와 검사는 리플이 강제", "AI 가 단계를 건너뛰거나 '꼭 고쳐야 할 곳'을 빠뜨리면 리플이 이유와 함께 돌려보내고, AI 가 고쳐서 다시 냅니다"},
        {"누가 써도 같은 결과", "Claude 대화로 하든 자동으로 하든 같은 규칙·같은 계산을 쓰고, 어떤 규칙 버전으로 했는지 기록합니다"},
        {"모르면 [확인 필요]", "요청서만으로 알 수 없는 것은 지어내지 않고 빈칸으로 남겨 담당자가 확인하게 합니다. 단가·금액은 담당자가 정합니다"},
        {"모든 처리는 기록", "접수·AI 답변·반려·계산·승인·파일 출력까지 지울 수 없는 기록으로 남겨 나중에 확인하고 개선에 씁니다"},
    };

    private static final Map<String, String> GATES = new LinkedHashMap<>();

    static {
        GATES.put("CR_TEMPLATE", "요청서 형식 — 꼭 써야 할 칸, 날짜 형식, 긴급도(상·중·하)");
        GATES.put("SCHEMA", "AI 답의 형식 — 빠진 칸이 없는지, 정해진 값(변경 유형 등)만 썼는지");
        GATES.put("INFRA_REF", "AI 가 고른 인프라 구성요소(톰캣·DB·인증서 등)가 운영 환경 목록에 실제로 있는지");
        GATES.put("TARGET_EXISTS", "AI 가 말한 화면·프로그램·DB·서버·방화벽 정책이 실제로 있는지 (새로 만들 것은 따로 표시)");
        GATES.put("EVIDENCE_EXISTS", "기존 것을 바꾼다면 그 위치(파일·줄)를 반드시 근거로 댔는지");
        GATES.put("EVIDENCE_VALID", "근거로 댄 파일·줄이 실제로 있는지");
        GATES.put("CANDIDATE_COVERAGE", "리플이 찾은 '꼭 고쳐야 할 곳'을 AI 가 빠뜨리지 않았는지 (빼려면 이유 필요)");
        GATES.put("REQUIREMENT_EXISTS", "근거로 든 요구사항 번호가 계약 문서에 실제로 있는지");
        GATES.put("QUOTE_MATCH", "요구사항 문장을 원문 그대로 인용했는지 (무상·변경 판정은 인용 필수)");
        GATES.put("SCOPE_BOUNDARY", "신규/변경 경계 — 세 질문(기준선이 요구하는 일인가·새 동작인가·값만 바꾸면 되나)의 답과 판정이 맞는지, 앞 단계와 어긋나지 않는지");
        GATES.put("KNOWLEDGE_QUOTE", "계약서·회의록·과거 CR 을 인용했다면 승인된 문서의 원문과 똑같은지");
        GATES.put("ORDER", "단계 순서 — 지금 단계만 진행 가능, 리플 계산 단계는 AI 가 대신할 수 없음");
    }

    private JsonNode crs() {
        Map<String, Session> latest = latestCompletedByCr();
        Map<String, Session> running = new LinkedHashMap<>();
        for (Session s : loadSessions()) {
            if (!s.isComplete() && !hidden(s)) {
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
                Session r = running.get(e.getKey());
                if (r != null && r.createdAt.compareTo(e.getValue().createdAt) >= 0) {
                    o.set("running", summary(r));
                }
            }
        }
        // 자유 문장 초안 등 — 아직 분석 중이고 완료된 적 없는 CR
        for (Map.Entry<String, Session> e : running.entrySet()) {
            if (!crIds().contains(e.getKey()) && !latest.containsKey(e.getKey())) {
                ObjectNode o = arr.addObject();
                o.put("crId", e.getKey());
                o.put("title", Json.text(e.getValue().cr, "title"));
                o.put("department", Json.text(e.getValue().cr, "department"));
                o.put("urgency", Json.text(e.getValue().cr, "urgency"));
                o.put("requestDate", Json.text(e.getValue().cr, "requestDate"));
                o.put("hasGold", false);
                o.set("running", summary(e.getValue()));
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
        o.set("rateReference", Json.valueToTree(Yaml.map(engine.spec.rateCard, "reference")));
        return o;
    }

    private JsonNode report(String id) {
        ObjectNode o = Json.obj();
        o.put("sessionId", id);
        o.put("markdown", engine.report(id));
        return o;
    }

    /** 실제 AI 30회 실측 원본 (docs/experiment/results.json) — 화면에서 흔들림 지표를 계산해 보여 준다. 없으면 빈 배열. */
    private JsonNode experiment() throws IOException {
        java.nio.file.Path f = engine.spec.root.resolve("docs/experiment/results.json");
        return java.nio.file.Files.isRegularFile(f) ? Json.read(f) : Json.arr();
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

    // ================================================================== 검토·고객 보고서·출력

    private JsonNode review(HttpExchange ex, String id) throws IOException {
        byte[] data;
        try (InputStream in = ex.getRequestBody()) {
            data = in.readNBytes(64 * 1024 + 1);
        }
        if (data.length > 64 * 1024) {
            throw new IllegalArgumentException("검토 내용이 너무 깁니다");
        }
        Session s = engine.review(id, Json.MAPPER.readTree(data.length == 0 ? "{}".getBytes() : data));
        ObjectNode o = summary(s);
        o.set("review", s.review);
        return o;
    }

    private JsonNode clientReport(String id, boolean detail) {
        return new ClientReport(engine.spec, engine.index()).build(engine.get(id), detail);
    }

    private static final Map<String, String> SECTION_NAME = Map.of("all", "", "impact", "_영향범위", "scope", "_무상유상",
            "risk", "_위험도공수", "schedule", "_작업일정", "artifacts", "_고칠문서", "confirm", "_확인요청");

    private static String section(Map<String, String> q) {
        String s = q.getOrDefault("section", "all");
        if (!SECTION_NAME.containsKey(s)) {
            throw new IllegalArgumentException("section 은 " + SECTION_NAME.keySet() + " 중 하나입니다");
        }
        return s;
    }

    private static String fileName(Session s, boolean detail, String ext) {
        return fileName(s, detail, ext, "all");
    }

    private static String fileName(Session s, boolean detail, String ext, String section) {
        String st = s.review == null ? "초안" : switch (s.review.path("status").asText()) {
            case "APPROVED" -> "확정";
            case "REJECTED" -> "반려";
            default -> "초안";
        };
        return s.crId + "_영향도분석" + SECTION_NAME.get(section) + "_" + st + (detail ? "_상세" : "") + "." + ext;
    }

    private void exportXlsx(HttpExchange ex, String id, boolean detail, String section) throws IOException {
        Session s = engine.get(id);
        ClientReport cr = new ClientReport(engine.spec, engine.index());
        byte[] b = cr.xlsx(cr.build(s, detail), section);
        String name = fileName(s, detail, "xlsx", section);
        sendFile(ex, b, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", name);
        engine.decisions().record(nowText(), s.id, "EXPORT", "XLSX", name, "", b.length + " bytes");
    }

    /** 만들 수 있는 산출물 목록 — 종류별로 사람이 채울 칸 수를 함께 준다 (화면 버튼용). */
    private JsonNode deliverables(String id) {
        Session s = engine.get(id);
        com.ripple.deliverable.Deliverables dv = new com.ripple.deliverable.Deliverables(engine.spec, engine.index(),
                new com.ripple.deliverable.EvidenceStore(engine.workDir))
                .designs(new com.ripple.deliverable.DesignStore(engine.workDir));
        ObjectNode o = Json.obj();
        ArrayNode items = o.putArray("items");
        for (String t : dv.available(s)) {
            com.ripple.deliverable.Doc d = dv.build(s, t);
            ObjectNode x = items.addObject();
            x.put("type", t);
            x.put("name", com.ripple.deliverable.Deliverables.nameOf(t));
            x.put("sections", d.sections.size());
            x.put("toFill", d.countTbd());
            x.put("afterWork", d.countAfter());
        }
        ArrayNode f = o.putArray("formats");
        com.ripple.deliverable.DocRenderer.FORMATS.forEach(f::add);
        return o;
    }

    /** 산출물 초안 한 건을 파일로 (엑셀·워드·한글·PDF·마크다운). */
    private void exportDeliverable(HttpExchange ex, String id, String type, String format) throws IOException {
        Session s = engine.get(id);
        com.ripple.deliverable.Doc d = new com.ripple.deliverable.Deliverables(engine.spec, engine.index(),
                new com.ripple.deliverable.EvidenceStore(engine.workDir))
                .designs(new com.ripple.deliverable.DesignStore(engine.workDir)).build(s, type);
        // 그 형식(워드·엑셀)의 양식이 이 프로젝트에 등록되어 있으면 그 양식에 채운다
        byte[] b = com.ripple.deliverable.TemplateRegistry.load(engine.spec.root).render(d, type, format);
        String name = com.ripple.deliverable.Deliverables.fileName(s, type, format);
        sendFile(ex, b, com.ripple.deliverable.DocRenderer.contentType(format), name);
        engine.decisions().record(nowText(), s.id, "EXPORT", "DELIVERABLE", name, "", b.length + " bytes");
    }

    private static final String LOCAL = "(127\\.0\\.0\\.1|localhost|\\[::1\\])(:\\d+)?";

    /**
     * 모든 요청이 거치는 문. 다른 웹 페이지가 사용자의 브라우저로 127.0.0.1 에 몰래 요청을 보내는 일을 막는다.
     * <ul>
     * <li>주소(Host)가 이 컴퓨터가 아니면 전부 거부 — 다른 사이트 이름을 이 컴퓨터로 돌려 내용을 읽어 가는 수법을 막는다.</li>
     * <li>/api 는 다른 사이트에서 온 요청(Origin, Sec-Fetch-Site)이면 읽기도 거부.</li>
     * <li>읽기가 아닌 요청은 화면이 붙이는 X-Ripple 머리말이 있어야 한다 — 브라우저는 다른 사이트가 이 머리말을
     * 붙이는 것을 (서버가 허락하지 않는 한) 막는다. 서버는 허락하지 않는다.</li>
     * </ul>
     */
    private static void guard(HttpExchange ex, String method, String path) {
        String host = String.valueOf(ex.getRequestHeaders().getFirst("Host"));
        if (!host.matches(LOCAL)) {
            throw new SecurityException("이 주소로는 리플을 열 수 없습니다 — http://127.0.0.1 주소로 여세요");
        }
        if (!path.startsWith("/api/")) {
            if (!"GET".equals(method)) {
                throw new SecurityException("이 요청은 리플 화면에서만 보낼 수 있습니다");
            }
            return;
        }
        String origin = ex.getRequestHeaders().getFirst("Origin");
        String site = ex.getRequestHeaders().getFirst("Sec-Fetch-Site");
        boolean originOk = origin == null || origin.matches("https?://" + LOCAL);
        boolean siteOk = site == null || site.equals("same-origin") || site.equals("none");
        boolean marked = "GET".equals(method) || ex.getRequestHeaders().getFirst("X-Ripple") != null;
        if (!originOk || !siteOk || !marked) {
            throw new SecurityException("이 요청은 리플 화면에서만 보낼 수 있습니다");
        }
    }

    /** 예전 이름 — 문(guard)이 모든 요청을 이미 검사한다. 파일을 쓰거나 명령을 돌리는 곳에 표시로 남긴다. */
    private void localOnly(HttpExchange ex) {
        guard(ex, ex.getRequestMethod(), ex.getRequestURI().getPath());
    }

    /** 단가·공수 기준 저장 — 검사에 걸리면 아무것도 쓰지 않는다. 저장하면 설정을 다시 읽는다 (이미 끝난 분석의 숫자는 그대로). */
    private synchronized JsonNode rulesSave(HttpExchange ex) throws IOException {
        localOnly(ex);
        byte[] data = readBody(ex, MAX_UPLOAD);
        String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        ObjectNode r = com.ripple.spec.RulesEditor.save(engine.spec, Json.MAPPER.readTree(data.length == 0 ? "{}".getBytes() : data), engine.workDir, stamp);
        if (r.path("ok").asBoolean() && !r.path("changed").isEmpty()) {
            List<String> changed = new ArrayList<>();
            r.path("changed").forEach(c -> changed.add(c.asText()));
            RippleEngine next = new RippleEngine(new com.ripple.spec.Spec(engine.spec.root), engine.workDir, java.time.Clock.system(java.time.ZoneId.of("Asia/Seoul")));
            next.index();
            this.engine = next;
            this.knowledge = new KnowledgeApi(next);
            this.qualityCache = null;
            next.decisions().record(nowText(), "-", "RULES", "CHANGE", String.join(" / ", changed), "화면에서 고침", "규칙 버전 " + next.spec.specHash);
        }
        return r;
    }

    private Session completed(String id, String what) {
        Session s = engine.get(id);
        if (!s.isComplete()) {
            throw new IllegalStateException("분석이 끝난 세션만 " + what + " (현재 " + s.phase + ")");
        }
        return s;
    }

    /** 설계 내용 올리기 — 명령줄 `ripple design` 과 같은 검사. 하나라도 걸리면 전부 받지 않고 사유를 돌려준다. */
    private JsonNode designAdd(HttpExchange ex, String id) throws IOException {
        localOnly(ex);
        Session s = completed(id, "설계를 올릴 수 있습니다");
        String text = new String(readBody(ex, MAX_UPLOAD), StandardCharsets.UTF_8);
        com.ripple.deliverable.DesignStore store = new com.ripple.deliverable.DesignStore(engine.workDir);
        com.ripple.deliverable.DesignStore.Result r = store.importText(s, text, engine.spec, nowText());
        if (r.ok()) {
            engine.decisions().record(nowText(), s.id, "DESIGN", "ACCEPT", r.accepted() + "건 (변경 대상 " + r.total() + "곳)", "화면에서 올림", "");
        } else {
            engine.decisions().record(nowText(), s.id, "DESIGN", "REJECT", r.errors().size() + "건 거부", "화면에서 올림", String.join(" / ", r.errors()));
        }
        ObjectNode o = Json.obj();
        o.put("ok", r.ok());
        o.put("accepted", r.accepted());
        ArrayNode errs = o.putArray("errors");
        r.errors().forEach(errs::add);
        o.set("view", store.view(s));
        return o;
    }

    private JsonNode testStatus(String id) {
        Session s = engine.get(id);
        java.nio.file.Path kit = com.ripple.deliverable.Catalog.kitDir(engine, s);
        ObjectNode o = com.ripple.deliverable.TestRunner.status(kit);
        java.nio.file.Path spec = kit.resolve(com.ripple.deliverable.TestKit.SPEC);
        o.put("spec", Files.exists(spec) ? Files2.read(spec) : "");
        return o;
    }

    /** 시험 도구 만들기 — 명령줄 `ripple test-kit` 과 같다. 이미 적어 둔 스크립트는 건드리지 않는다. */
    private JsonNode testKit(HttpExchange ex, String id, String baseUrl) {
        localOnly(ex);
        Session s = completed(id, "시험 도구를 만들 수 있습니다");
        java.nio.file.Path kit = com.ripple.deliverable.Catalog.kitDir(engine, s);
        List<String> made = com.ripple.deliverable.TestKit.write(kit, s, engine.index(), baseUrl);
        engine.decisions().record(nowText(), s.id, "TEST", "KIT", String.join(", ", made), kit.toString(), "");
        return testStatus(id);
    }

    /** 시험 스크립트 저장 — 사람이나 AI 가 적은 테스트케이스. 전 것은 .bak 으로 남긴다. */
    private JsonNode testSpec(HttpExchange ex, String id) throws IOException {
        localOnly(ex);
        Session s = completed(id, "시험 스크립트를 저장할 수 있습니다");
        java.nio.file.Path kit = com.ripple.deliverable.Catalog.kitDir(engine, s);
        java.nio.file.Path spec = kit.resolve(com.ripple.deliverable.TestKit.SPEC);
        if (!Files.exists(spec)) {
            throw new IllegalStateException("시험 도구가 없습니다 — 먼저 '시험 도구 만들기'를 누르세요");
        }
        String text = new String(readBody(ex, 512 * 1024), StandardCharsets.UTF_8);
        if (text.isBlank()) {
            throw new IllegalArgumentException("빈 스크립트는 저장하지 않습니다");
        }
        Files.copy(spec, kit.resolve(com.ripple.deliverable.TestKit.SPEC + ".bak"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files2.write(spec, text);
        engine.decisions().record(nowText(), s.id, "TEST", "SPEC", "테스트케이스 " + com.ripple.deliverable.TestRunner.activeTests(text) + "건", spec.toString(), "");
        return testStatus(id);
    }

    /** 시험 돌리기 — 준비(내려받기) 또는 실행. 정해진 명령만 돌리고, 끝나기를 기다리지 않는다. */
    private JsonNode testRun(HttpExchange ex, String id, String step, String baseUrl, String tester) {
        localOnly(ex);
        Session s = completed(id, "시험을 돌릴 수 있습니다");
        java.nio.file.Path kit = com.ripple.deliverable.Catalog.kitDir(engine, s);
        com.ripple.deliverable.TestRunner.start(kit, step, baseUrl, tester);
        engine.decisions().record(nowText(), s.id, "TEST", com.ripple.deliverable.TestRunner.PREPARE.equals(step) ? "PREPARE" : "RUN",
                com.ripple.deliverable.TestRunner.PREPARE.equals(step) ? "Playwright 내려받기" : "앱 주소 " + baseUrl, kit.toString(), "");
        return testStatus(id);
    }

    /** 단위·통합 테스트 결과서 — 등록한 결과서 템플릿(테스트케이스 블록)에 시험 기록을 채워 워드로. */
    private void exportTestResult(HttpExchange ex, String id) throws IOException {
        Session s = engine.get(id);
        java.nio.file.Path tpl = com.ripple.deliverable.TemplateRegistry.load(engine.spec.root).fileFor(com.ripple.deliverable.Deliverables.TEST_RESULT);
        if (tpl == null) {
            throw new IllegalArgumentException("테스트 결과서 템플릿(워드)이 등록되어 있지 않습니다 — '새 변경 요청' 화면의 '산출물 템플릿'에 올려 주세요");
        }
        java.nio.file.Path run = com.ripple.deliverable.Catalog.kitDir(engine, s).resolve("run");
        com.ripple.deliverable.TestRunFiller.Result r = com.ripple.deliverable.TestRunFiller.fill(java.nio.file.Files.readAllBytes(tpl), s,
                com.ripple.util.Yaml.str(engine.spec.project, "name"), run, com.ripple.deliverable.TestScript.ids(s));
        if (!r.ok()) {
            engine.decisions().record(nowText(), s.id, "EVIDENCE", "REJECT", r.errors().size() + "건 거부", run.toString(), String.join(" / ", r.errors()));
            throw new IllegalArgumentException("시험 기록을 받지 않았습니다 — " + String.join(" / ", r.errors()));
        }
        String name = s.crId + "_단위통합테스트결과서.docx";
        sendFile(ex, r.docx(), com.ripple.deliverable.DocRenderer.contentType("docx"), name);
        engine.decisions().record(nowText(), s.id, "EXPORT", "TEMPLATE", name, tpl.getFileName().toString(), r.report().get(0));
    }

    /** 이 CR 의 처리 기록(결정 기록)을 엑셀로. */
    private void exportLog(HttpExchange ex, String id) throws IOException {
        Session s = engine.get(id);
        com.ripple.util.XlsxWriter w = new com.ripple.util.XlsxWriter();
        com.ripple.util.XlsxWriter.Sheet sh = w.sheet("처리 기록").widths(18, 14, 12, 60, 30, 24).freeze(3);
        sh.styled(com.ripple.util.XlsxWriter.TITLE, "처리 기록 — " + s.crId + " " + Json.text(s.cr, "title"));
        sh.row("분석 번호 " + s.id);
        sh.styled(com.ripple.util.XlsxWriter.HEADER, "시각", "단계", "결정", "내용", "근거", "결과");
        for (JsonNode d : decisions(s.id, 2000)) {
            sh.styled(com.ripple.util.XlsxWriter.WRAP, Json.text(d, "ts"), Json.text(d, "phase"), Json.text(d, "decision"), Json.text(d, "why"),
                    Json.text(d, "evidence"), Json.text(d, "result"));
        }
        String name = s.crId + "_처리기록.xlsx";
        sendFile(ex, w.toBytes(), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", name);
    }

    static String nowText() {
        return java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ');
    }

    private void exportPdf(HttpExchange ex, String id, boolean detail, String section) throws Exception {
        Session s = engine.get(id);
        new ClientReport(engine.spec, engine.index()).build(s, detail);   // 완료 여부 검사
        String url = "http://127.0.0.1:" + port + "/?print=1#/report/" + java.net.URLEncoder.encode(id, StandardCharsets.UTF_8)
                + "/" + (detail ? "detail" : "summary") + ("all".equals(section) ? "" : "/" + section);
        byte[] b = PdfRenderer.render(url);
        if (b == null) {
            send(ex, 409, error("PDF 를 만들 브라우저(Edge·Chrome)를 찾지 못했습니다 — 화면의 인쇄 → 'PDF 로 저장' 을 쓰거나 "
                    + "환경변수 RIPPLE_BROWSER 에 브라우저 경로를 지정하세요"));
            return;
        }
        String name = fileName(s, detail, "pdf", section);
        sendFile(ex, b, "application/pdf", name);
        engine.decisions().record(nowText(), s.id, "EXPORT", "PDF", name, "", b.length + " bytes");
    }

    /** 요청 본문 (최대 크기 넘으면 거절). */
    private static byte[] readBody(HttpExchange ex, long max) throws IOException {
        byte[] data;
        try (InputStream in = ex.getRequestBody()) {
            data = in.readNBytes((int) max + 1);
        }
        if (data.length > max) {
            throw new IllegalArgumentException("파일이 너무 큽니다 (최대 " + (max >> 20) + "MB)");
        }
        if (data.length == 0) {
            throw new IllegalArgumentException("빈 파일입니다");
        }
        return data;
    }

    private static void sendFile(HttpExchange ex, byte[] b, String type, String name) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"report." + name.substring(name.lastIndexOf('.') + 1)
                + "\"; filename*=UTF-8''" + java.net.URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20"));
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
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

    /** 이 프로젝트에 등록한 산출물 템플릿. */
    private JsonNode templates() {
        ObjectNode o = Json.obj();
        com.fasterxml.jackson.databind.node.ArrayNode a = o.putArray("templates");
        com.ripple.deliverable.TemplateRegistry.load(engine.spec.root).entries().forEach((t, f) -> {
            ObjectNode e = a.addObject();
            e.put("type", t);
            e.put("typeName", com.ripple.deliverable.Deliverables.nameOf(t));
            e.put("file", f);
        });
        com.fasterxml.jackson.databind.node.ArrayNode types = o.putArray("types");
        List<String> all = new ArrayList<>(com.ripple.deliverable.Deliverables.TYPES.keySet());
        all.add(com.ripple.deliverable.Deliverables.TEST_RESULT);
        all.forEach(t -> types.addObject().put("type", t).put("typeName", com.ripple.deliverable.Deliverables.nameOf(t)));
        return o;
    }

    /**
     * 산출물 템플릿 올리기 — 워드·엑셀. 어느 산출물 것인지 맞춰 보고, 뚜렷하면 등록한다 (아니면 후보만 돌려준다).
     * 워드는 그 파일에 직접 채우고, 엑셀은 구역·열 구성만 따른다.
     */
    private JsonNode templateAdd(HttpExchange ex, String name, String type) throws IOException {
        String safe = Path.of(name).getFileName().toString().replaceAll("[\\\\/:*?\"<>|]", "_");
        String lower = safe.toLowerCase();
        if (!lower.endsWith(".docx") && !lower.endsWith(".xlsx")) {
            throw new IllegalArgumentException("워드(.docx) 또는 엑셀(.xlsx) 파일만 올릴 수 있습니다"
                    + (lower.endsWith(".doc") || lower.endsWith(".xls") ? " — 옛 형식(.doc·.xls)은 새 형식으로 저장해 올려 주세요" : ""));
        }
        byte[] data = readBody(ex, MAX_UPLOAD);
        com.ripple.ingest.Extracted x = com.ripple.ingest.DocParser.parse(safe, data);
        if (!x.status.usable()) {
            throw new IllegalArgumentException("템플릿 파일을 읽지 못했습니다 — " + x.status.label + (x.statusDetail == null ? "" : ": " + x.statusDetail));
        }
        // 이름만 .docx·.xlsx 이고 속은 다른 파일 — 템플릿으로는 채울 수 없다 (지식 문서와 달리 글만 뽑아 쓰지 않는다)
        String want = lower.endsWith(".docx") ? "docx" : "xlsx";
        if (!want.equals(x.format)) {
            throw new IllegalArgumentException("템플릿 파일을 읽지 못했습니다 — 이름은 ." + want + " 이지만 속은 " + ("docx".equals(want) ? "워드" : "엑셀")
                    + " 파일이 아닙니다. " + ("docx".equals(want) ? "워드" : "엑셀") + "에서 다시 저장해 올려 주세요");
        }
        if (x.lines.isEmpty()) {
            throw new IllegalArgumentException("템플릿 파일에 내용이 없습니다 — 제목·표가 있는 양식을 올려 주세요");
        }
        com.ripple.deliverable.Deliverables dv = new com.ripple.deliverable.Deliverables(engine.spec, engine.index());
        List<com.ripple.deliverable.TemplateRegistry.Guess> gs = com.ripple.deliverable.TemplateRegistry.guess(safe, x, dv);
        ObjectNode o = Json.obj();
        o.put("name", safe);
        o.put("kind", lower.endsWith(".docx") ? "docx" : "xlsx");
        com.fasterxml.jackson.databind.node.ArrayNode cands = o.putArray("candidates");
        gs.forEach(g -> cands.addObject().put("type", g.type()).put("typeName", com.ripple.deliverable.Deliverables.nameOf(g.type()))
                .put("nameMatch", g.nameMatch()).put("sections", g.sections()).put("tables", g.tables()));
        if (type == null || type.isBlank()) {
            if (!com.ripple.deliverable.TemplateRegistry.confident(gs)) {
                o.put("registered", false);
                o.put("note", "어느 산출물의 템플릿인지 뚜렷하지 않습니다 — 아래에서 골라 주세요");
                return o;
            }
            type = gs.get(0).type();
        }
        List<com.ripple.deliverable.TemplateReader.Block> outline = com.ripple.deliverable.TemplateReader.outline(x);
        boolean capture = com.ripple.deliverable.TemplateReader.wantsCapture(outline);
        Path dir = engine.workDir.resolve("uploads");
        Files.createDirectories(dir);
        Path tmp = dir.resolve(System.currentTimeMillis() + "-" + safe);
        Files.write(tmp, data);
        List<String> fills = new ArrayList<>();
        List<String> untouched = new ArrayList<>();
        String how;
        if (lower.endsWith(".docx")) {
            boolean blocks = outline.stream().anyMatch(b -> b.heading() != null && b.heading().strip().matches("^TC-[A-Za-z]+-\\d+.*"));
            // 블록 템플릿은 STEP 마다 캡처 자리가 있다 — 이 프로젝트는 캡처를 요구한다
            if (blocks && !capture) {
                capture = true;
            }
            if (blocks) {
                how = "테스트케이스 블록 템플릿입니다 — 화면 시험 기록과 함께 채웁니다 (ripple test-kit → 시험 → ripple fill --run). 블록과 STEP 을 시험 수만큼 복사합니다";
            } else {
                com.ripple.deliverable.TemplateFiller.Report rep = com.ripple.deliverable.TemplateFiller.fill(data, dv.skeleton(type)).report();
                rep.tables.forEach(t -> fills.add(t.replaceAll(" \\(\\d+행\\)$", "")));
                untouched.addAll(rep.untouched);
                untouched.addAll(rep.unmappedColumns);
                how = "이 산출물을 워드로 받으면 이 템플릿에 채워 나옵니다 (표지·결재란·모양 그대로)";
            }
            // 채워 보는 데까지 통과한 뒤에 등록한다 — 채우지 못하는 파일이 등록된 채 남지 않게
            com.ripple.deliverable.TemplateRegistry.register(engine.spec.root, type, tmp, safe, capture, null);
        } else {
            String yaml = com.ripple.deliverable.TemplateReader.suggest(safe, outline, dv.skeleton(type));
            com.ripple.deliverable.TemplateFiller.Report rep = com.ripple.deliverable.XlsxFiller.fill(data, dv.skeleton(type)).report();
            com.ripple.deliverable.TemplateRegistry.register(engine.spec.root, type, tmp, safe, capture, yaml);
            yaml.lines().filter(l -> l.strip().startsWith("- {key:") && l.contains("# 리플")).forEach(l -> fills.add(l.strip().replaceAll("^- \\{key: [^,}]+, title: \"(.*)\"\\}\\s*# 리플 '(.*)'$", "구역 \"$1\" ← $2")));
            rep.tables.forEach(t -> fills.add(t.replaceAll(" \\(\\d+행\\)$", "")));
            untouched.addAll(rep.untouched);
            untouched.addAll(rep.unmappedColumns);
            how = "이 산출물을 엑셀로 받으면 이 템플릿에 채워 나옵니다 (시트·서식·결재란 그대로). 다른 형식은 이 템플릿의 구역·열 구성을 따릅니다";
        }
        Files.deleteIfExists(tmp);
        o.put("registered", true);
        o.put("type", type);
        o.put("typeName", com.ripple.deliverable.Deliverables.nameOf(type));
        o.put("capture", capture);
        o.put("note", how);
        o.set("fills", Json.valueToTree(fills));
        o.set("untouched", Json.valueToTree(untouched));
        return o;
    }

    private JsonNode upload(HttpExchange ex, String name) throws IOException {
        String safe = Path.of(name).getFileName().toString().replaceAll("[^A-Za-z0-9가-힣._-]", "_");
        if (!safe.toLowerCase().endsWith(".xlsx") && !safe.toLowerCase().endsWith(".json")) {
            throw new IllegalArgumentException("요청서는 xlsx(요청서 양식) 또는 json 파일만 올릴 수 있습니다 — 산출물 템플릿(워드·엑셀)은 위 '산출물 템플릿' 칸에 올려 주세요");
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
        if (s.infra != null) {
            o.put("category", s.infra.path("category").asText("APP"));
            o.put("categoryLabel", s.infra.path("categoryLabel").asText("앱"));
            o.put("downtime", s.infra.path("downtime").path("required").asBoolean(false));
        }
        if (s.schedule != null && s.schedule.has("releaseMin")) {
            o.put("releaseMin", s.schedule.path("releaseMin").asText());
            o.put("releaseMax", s.schedule.path("releaseMax").asText());
            o.put("scheduleStatus", s.schedule.path("status").asText());
        }
        if (s.trace != null) {
            o.put("impacts", s.trace.path("impacts").size());
        }
        if (s.coherence != null) {
            o.put("warnings", s.coherence.path("warnings").size());
            o.put("blanks", s.coherence.path("blanks").asInt());
        }
        o.put("completedAt", s.completedAt);
        o.put("draft", s.cr != null && s.cr.path("draft").asBoolean(false));
        if (s.intent != null) {
            int q = s.intent.path("questions").size() + (s.cr == null ? 0 : s.cr.path("missingFields").size());
            int answered = 0;
            if (s.review != null) {
                var it = s.review.path("answers").fields();
                while (it.hasNext()) {
                    answered += it.next().getValue().asText("").isBlank() ? 0 : 1;
                }
            }
            o.put("openQuestions", Math.max(0, q - answered));
        }
        if (s.review != null) {
            o.put("reviewStatus", s.review.path("status").asText());
            o.put("reviewer", s.review.path("reviewer").asText());
            o.put("reviewedAt", s.review.path("at").asText());
            if (s.review.has("scopeDecision")) {
                o.put("finalScope", s.review.path("scopeDecision").asText());
            }
            if (s.review.has("riskLevel")) {
                o.put("finalRisk", s.review.path("riskLevel").asText());
            }
            if (s.review.has("finalMd")) {
                o.put("finalMd", s.review.path("finalMd").asDouble());
            }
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
                } catch (RippleEngine.BrokenSession e) {
                    // 깨진 파일은 목록에서 빠지지만 숨기지 않는다 — 요청함 위에 알린다 (brokenSessions)
                } catch (RuntimeException e) {
                    // 분석 파일이 아닌 것
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        out.sort(Comparator.comparing((Session x) -> x.createdAt == null ? "" : x.createdAt).thenComparing(x -> x.id).reversed());
        return out;
    }

    /** 요청함·통계에서 빼는 세션 — 정답셋 검증용(verify), 실제 AI 분석 기록(recorded, '실제 AI 분석' 화면에서 따로 봄) */
    private static boolean hidden(Session s) {
        return "verify".equals(s.mode) || RECORDED.equals(s.mode);
    }

    static final String RECORDED = "recorded";

    /**
     * 실제 AI 분석 기록 — Claude(Sonnet)가 리플에 연결해 직접 분석한 원본(docs/experiment/live/LIVE-*.json 11.23 채팅 실시간 + docs/experiment/runs/B-*.json 11.01 실측 15건).
     * 키·인터넷 없이도 AI 가 낸 답, 리플이 거부한 이유, 고쳐서 통과한 과정을 화면으로 볼 수 있게 작업 폴더로 가져와 보여 준다.
     * 원본 파일은 고치지 않는다 (가져온 사본만 mode=recorded).
     */
    private JsonNode aiRuns() {
        Path exp = engine.spec.root.resolve("docs").resolve("experiment");
        ObjectNode out = Json.obj();
        out.put("model", "Claude Sonnet (Claude Code 서브 에이전트, MCP 로 리플에 연결)");
        out.put("measuredAt", "2026-11-01");
        out.put("source", "docs/experiment/runs/B-*.json, docs/experiment/live/LIVE-*.json");
        ArrayNode runs = out.putArray("runs");
        // 11.23 채팅으로 실시간 분석한 기록을 먼저, 11.01 실측 15건을 그다음에 보인다
        addRuns(runs, exp.resolve("live"), "LIVE-CR-\\d{3}-\\d+\\.json", "docs/experiment/live/", true);
        addRuns(runs, exp.resolve("runs"), "B-CR-\\d{3}-\\d+\\.json", "docs/experiment/runs/", false);
        return out;
    }

    private void addRuns(ArrayNode runs, Path dir, String pattern, String prefix, boolean live) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> st = Files.list(dir)) {
            for (Path p : st.filter(x -> x.getFileName().toString().matches(pattern)).sorted().toList()) {
                ObjectNode raw = (ObjectNode) Json.read(p);
                String id = Json.text(raw, "id");
                if (id == null) {
                    continue;
                }
                Path target = engine.workDir.resolve("sessions").resolve(id + ".json");
                if (!Files.exists(target)) {
                    raw.put("mode", RECORDED);
                    Json.write(target, raw);
                }
                Session s = engine.get(id);
                ObjectNode o = summary(s);
                String name = p.getFileName().toString();
                o.put("runId", name.replace(".json", ""));
                o.put("run", Integer.parseInt(name.replaceAll(".*-(\\d+)\\.json", "$1")));
                o.put("source", prefix + name);
                o.put("live", live);
                o.put("durationMillis", s.durationMillis);
                ArrayNode log = o.putArray("rejectionLog");
                s.rejectionLog.forEach(log::add);
                runs.add(o);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Map<String, Session> latestCompletedByCr() {
        Map<String, Session> m = new LinkedHashMap<>();
        for (Session s : loadSessions()) {
            if (s.isComplete() && !hidden(s)) {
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
                try {
                    m.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8),
                            URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("주소의 글자 표기(%)가 잘못됐습니다: " + kv.substring(0, i));
                }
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
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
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
        if (r.endsWith(".woff2")) {
            return "font/woff2";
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
