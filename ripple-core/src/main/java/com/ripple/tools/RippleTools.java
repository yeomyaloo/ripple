package com.ripple.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import com.ripple.graph.GraphQueries;
import com.ripple.index.ArtifactIndex;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** 도구 구현 — MCP(채팅)와 API 모드가 같은 구현을 쓴다. 정의는 ripple-spec/tools.yaml. */
public final class RippleTools {
    private RippleEngine engine;
    private final String mode;
    /** 채팅 서버는 오래 떠 있다 — 그 사이 대시보드가 단가·기준 산출물을 바꾸면 다음 도구 호출 때 다시 읽는다 */
    private final boolean followChanges;
    private long specStamp = -1;

    public RippleTools(RippleEngine engine, String mode) {
        this.engine = engine;
        this.mode = mode;
        this.followChanges = "chat".equals(mode);
    }

    /** 지금 쓰는 설정의 지문 */
    public String specHash() {
        return engine.spec.specHash;
    }

    /** 설정 폴더(ripple-spec)와 기준 산출물 6종의 수정 시각·크기를 합친 값. 읽지 못하면 전 값 그대로. */
    private long stamp() {
        long h = 17;
        try (Stream<Path> s = Files.walk(engine.spec.root.resolve("ripple-spec"))) {
            for (Path p : s.filter(Files::isRegularFile).filter(x -> !x.getFileName().toString().endsWith(".tmp")).sorted().toList()) {
                h = h * 31 + Files.getLastModifiedTime(p).toMillis() + Files.size(p);
            }
            for (String key : List.of("requirements", "screens", "programs", "tables", "testcases", "rtm")) {
                Path a = engine.spec.artifact(key);
                if (a != null && Files.isRegularFile(a)) {
                    h = h * 31 + Files.getLastModifiedTime(a).toMillis() + Files.size(a);
                }
            }
            return h;
        } catch (IOException | RuntimeException e) {
            return specStamp;
        }
    }

    private synchronized void reloadIfChanged() {
        long now = stamp();
        if (specStamp == -1) {
            specStamp = now;
        } else if (now != specStamp) {
            try {
                engine = engine.reopened();
                specStamp = now;
            } catch (RuntimeException e) {
                // 쓰는 도중이거나 깨진 설정 — 전 설정으로 계속하고 다음 호출 때 다시 본다
            }
        }
    }

    /** tools.yaml → [{name, description, inputSchema}] */
    public ArrayNode definitions() {
        ArrayNode arr = Json.arr();
        for (Object t : Yaml.list(engine.spec.tools, "tools")) {
            ObjectNode o = Json.obj();
            o.put("name", Yaml.str(t, "name"));
            o.put("description", Yaml.str(t, "description"));
            o.set("inputSchema", Json.valueToTree(Yaml.map(t, "input")));
            arr.add(o);
        }
        return arr;
    }

    /** AI 에게 돌려주는 결과 — 개인정보(주민번호·이메일·전화번호·지정한 이름)를 가린다. */
    public JsonNode call(String name, JsonNode args) {
        if (followChanges) {
            reloadIfChanged();
        }
        // 어느 분석의 어느 단계에서 부른 것인지 — 제출하면 단계가 넘어가므로 부르기 전에 본다
        String sid = args == null ? "" : args.path("sessionId").asText("");
        if (!sid.isBlank()) {
            current = sid;
        }
        String phase = phaseOf(current);
        JsonNode out = engine.spec.masker.mask(raw(name, args));
        if (current == null && out.has("sessionId")) {
            current = out.path("sessionId").asText();
            phase = phaseOf(current);
        }
        if (current != null) {
            try {
                engine.usage().tool(engine.timestamp(), current, phase, name, args == null ? 0 : Json.compact(args).length(), Json.compact(out).length());
            } catch (RuntimeException e) {
                // 사용량 기록이 실패해도 분석은 계속한다
            }
        }
        return out;
    }

    /** 이 도구 묶음이 마지막으로 다룬 분석 — 분석 번호를 인자로 받지 않는 도구(검색·파일 읽기)를 그 분석에 붙여 센다. */
    private String current;

    private String phaseOf(String sessionId) {
        if (sessionId == null) {
            return "—";
        }
        try {
            return engine.get(sessionId).phase;
        } catch (RuntimeException e) {
            return "—";
        }
    }

    private JsonNode raw(String name, JsonNode args) {
        try {
            return switch (name) {
                case "ripple_list_crs" -> listCrs();
                case "ripple_start_session" -> start(Json.text(args, "crId"), Json.text(args, "request"), args);
                case "ripple_get_status" -> status(engine.get(req(args, "sessionId")));
                case "ripple_submit" -> submit(req(args, "sessionId"), req(args, "phase"), args.get("payload"));
                case "ripple_impact_candidates" -> candidates(engine.get(req(args, "sessionId")));
                case "ripple_find_references" -> references(req(args, "symbol"));
                case "ripple_get_screen" -> Json.valueToTree(engine.queries().screenSlice(req(args, "screenId")));
                case "ripple_search_code" -> search(req(args, "query"));
                case "ripple_read_file" -> readFile(req(args, "path"), args.path("fromLine").asInt(1), args.path("toLine").asInt(0));
                case "ripple_get_requirements" -> requirements(Json.text(args, "query"));
                case "ripple_get_artifacts" -> artifacts(req(args, "kind"));
                case "ripple_get_report" -> report(req(args, "sessionId"));
                case "ripple_similar_crs" -> similarCrs(args);
                case "ripple_search_docs" -> searchDocs(req(args, "query"), Json.text(args, "type"), args.path("k").asInt(5));
                case "ripple_get_infra" -> infra(Json.text(args, "id"), Json.text(args, "query"), Json.text(args, "env"));
                case "ripple_read_infra_file" -> readInfraFile(req(args, "path"), args.path("fromLine").asInt(1), args.path("toLine").asInt(0));
                case "ripple_open_dashboard" -> openDashboard(args.path("open").asBoolean(true));
                default -> error("알 수 없는 도구: " + name);
            };
        } catch (RuntimeException e) {
            return error(e.getMessage());
        }
    }

    private static String req(JsonNode args, String f) {
        String v = Json.text(args, f);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("필수 인자 누락: " + f);
        }
        return v;
    }

    /** 이 프로그램(채팅 MCP 서버) 안에서 켠 대시보드 — 같은 엔진을 쓰므로 채팅으로 진행하는 분석이 화면에 바로 보인다 */
    private static com.ripple.web.DashboardServer dashboard;
    private static int dashboardPort;

    private JsonNode openDashboard(boolean open) {
        synchronized (RippleTools.class) {
            if (dashboard == null) {
                // 같은 폴더의 대시보드가 이미 켜져 있으면(대시보드_실행.bat 등) 그 화면을 쓴다 — 화면이 두 개 뜨지 않게
                Integer existing = runningDashboardFor(engine.spec.root.toString());
                if (existing != null) {
                    String url = "http://127.0.0.1:" + existing + "/";
                    ObjectNode o = Json.obj();
                    o.put("url", url);
                    o.put("opened", false);
                    o.put("message", "리플 화면이 이미 켜져 있습니다: " + url + " — 분석을 진행하면 '요청함'에 '분석 중'으로 나타나고, 누르면 단계·거부·수정이 실시간으로 보입니다.");
                    return o;
                }
                com.ripple.web.DashboardServer d = new com.ripple.web.DashboardServer(engine);
                IOException last = null;
                for (int p = 8787; p < 8800 && dashboard == null; p++) {   // 8787 을 다른 프로그램이 쓰면 다음 번호
                    try {
                        dashboardPort = d.start(p);
                        dashboard = d;
                    } catch (IOException e) {
                        last = e;
                    }
                }
                if (dashboard == null) {
                    return error("대시보드를 켜지 못했습니다 (8787~8799 포트가 모두 사용 중): " + (last == null ? "" : last.getMessage()));
                }
            }
        }
        String url = "http://127.0.0.1:" + dashboardPort + "/";
        boolean opened = open && openBrowser(url);
        ObjectNode o = Json.obj();
        o.put("url", url);
        o.put("opened", opened);
        o.put("message", (opened ? "브라우저에서 " : "브라우저 주소창에 ") + url + (opened ? " 을 열었습니다. " : " 을 입력해 여세요. ")
                + "분석을 진행하면 '요청함'에 '분석 중'으로 나타나고, 누르면 단계·거부·수정이 실시간으로 보입니다.");
        return o;
    }

    /** 8787~8799 에서 같은 폴더(root)를 보여 주는 리플 대시보드를 찾는다. 없으면 null */
    private static Integer runningDashboardFor(String root) {
        java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofMillis(300)).build();
        for (int p = 8787; p < 8800; p++) {
            try {
                java.net.http.HttpResponse<String> r = http.send(
                        java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + p + "/api/overview"))
                                .timeout(java.time.Duration.ofMillis(800)).GET().build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
                String other = r.statusCode() == 200 ? Json.text(Json.parse(r.body()), "root") : null;
                // 짧은 이름(YEOMYA~1)·슬래시 차이가 있어도 같은 폴더인지 파일 시스템으로 비교
                if (other != null && Files.isSameFile(Path.of(root), Path.of(other))) {
                    return p;
                }
            } catch (Exception e) {
                // 그 포트에는 없음
            }
        }
        return null;
    }

    private static boolean openBrowser(String url) {
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            ProcessBuilder pb = os.contains("win") ? new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url)
                    : os.contains("mac") ? new ProcessBuilder("open", url) : new ProcessBuilder("xdg-open", url);
            pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectInput(ProcessBuilder.Redirect.PIPE);
            pb.start().getOutputStream().close();
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public static ObjectNode error(String msg) {
        ObjectNode o = Json.obj();
        o.put("error", msg);
        return o;
    }

    private JsonNode listCrs() {
        ArrayNode arr = Json.arr();
        Path dir = engine.spec.crPath("cases");
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".json")).sorted().toList()) {
                JsonNode cr = Json.read(p);
                ObjectNode o = Json.obj();
                o.put("crId", Json.text(cr, "crId"));
                o.put("title", Json.text(cr, "title"));
                o.put("urgency", Json.text(cr, "urgency"));
                arr.add(o);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return arr;
    }

    private JsonNode start(String crId, String request, JsonNode args) {
        Session s;
        if (crId != null && !crId.isBlank()) {
            s = engine.start(crId, mode);
        } else if (request != null && !request.isBlank()) {
            java.util.Map<String, String> hints = new java.util.LinkedHashMap<>();
            for (String k : List.of("title", "department", "requester", "desiredDate", "urgency", "reason")) {
                if (Json.text(args, k) != null) {
                    hints.put(k, Json.text(args, k));
                }
            }
            s = engine.startFromText(request, hints, mode);
        } else {
            return error("crId(예: CR-001) 또는 request(사용자가 말한 변경 요청 문장) 중 하나가 필요합니다");
        }
        ObjectNode o = status(s);
        o.set("cr", s.cr);
        if (s.cr.path("draft").asBoolean(false)) {
            o.put("draftNote", "CR 번호가 없어 자유 문장으로 요청서 초안 " + s.crId + " 을 만들었습니다. 비어 있는 칸("
                    + String.join(", ", Json.strings(s.cr, "missingFields")) + ")은 사용자에게 확인할 사항으로 남기세요");
        }
        o.put("systemPrompt", engine.spec.prompts.get("system"));
        return o;
    }

    private ObjectNode status(Session s) {
        ObjectNode o = Json.obj();
        o.put("sessionId", s.id);
        o.put("crId", s.crId);
        o.put("phase", s.phase);
        o.set("completedPhases", Json.valueToTree(s.completedPhases));
        o.put("submissions", s.submissions);
        o.put("rejections", s.totalRejections());
        o.put("specHash", s.specHash);
        o.put("instruction", engine.instruction(s));
        return o;
    }

    private JsonNode submit(String sessionId, String phase, JsonNode payload) {
        SubmitResult r = engine.submit(sessionId, phase.toUpperCase(Locale.ROOT), payload);
        return Json.valueToTree(r);
    }

    private JsonNode candidates(Session s) {
        if (s.intent == null) {
            return error("INTENT 가 아직 제출되지 않았습니다 (현재 " + s.phase + ")");
        }
        ObjectNode o = Json.obj();
        o.put("note", "enforced=true 인 필수 후보는 TRACE 의 impacts 에 넣거나 excluded 에 사유를 적어야 통과합니다");
        int enforced = 0;
        for (JsonNode c : s.candidates) {
            if (c.path("enforced").asBoolean()) {
                enforced++;
            }
        }
        o.put("total", s.candidates.size());
        o.put("enforced", enforced);
        o.set("candidates", s.candidates);
        return o;
    }

    private JsonNode references(String symbol) {
        ArrayNode arr = Json.arr();
        for (GraphQueries.Ref r : engine.queries().findReferences(symbol)) {
            ObjectNode o = Json.obj();
            o.put("key", r.key());
            o.put("location", r.location());
            o.put("detail", r.detail());
            arr.add(o);
        }
        ObjectNode o = Json.obj();
        o.put("symbol", symbol);
        o.put("count", arr.size());
        o.set("references", arr);
        return o;
    }

    private JsonNode search(String q) {
        ArrayNode arr = Json.arr();
        Path root = engine.spec.sourceRoot();
        int total = 0;
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : s.filter(Files::isRegularFile).filter(x -> !Files2.slash(root.relativize(x)).matches("(target|build|out|node_modules|\\.git|\\.gradle|\\.idea)/.*"))
                    .filter(x -> !x.toString().endsWith("data.sql")).sorted().toList()) {
                List<String> lines = Files2.lines(p);
                for (int i = 0; i < lines.size(); i++) {
                    if (lines.get(i).contains(q)) {
                        total++;
                        if (arr.size() < 50) {
                            arr.add(Files2.slash(root.relativize(p)) + ":" + (i + 1) + "  " + lines.get(i).trim());
                        }
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (UncheckedIOException e) {
            // 바이너리 등 읽을 수 없는 파일은 건너뛴다
        }
        ObjectNode o = Json.obj();
        o.put("query", q);
        o.put("count", arr.size());
        if (total > arr.size()) {
            o.put("truncated", true);
            o.put("total", total);
            o.put("note", "모두 " + total + "건 가운데 앞 50건만 보여 줍니다 — 더 구체적인 낱말로 다시 찾으세요");
        }
        o.set("hits", arr);
        return o;
    }

    private JsonNode readFile(String path, int from, int to) {
        if (path.contains("..")) {
            return error("상위 경로(..)는 읽을 수 없습니다");
        }
        Path p = engine.spec.sourceRoot().resolve(path);
        if (!Files.isRegularFile(p)) {
            return error("파일이 없습니다: " + path);
        }
        List<String> lines = Files2.lines(p);
        int a = Math.max(1, from);
        int b = to <= 0 ? Math.min(lines.size(), a + 199) : Math.min(lines.size(), to);
        StringBuilder sb = new StringBuilder();
        for (int i = a; i <= b; i++) {
            sb.append(i).append(": ").append(lines.get(i - 1)).append('\n');
        }
        ObjectNode o = Json.obj();
        o.put("path", path);
        o.put("lineCount", lines.size());
        o.put("content", sb.toString());
        return o;
    }

    private JsonNode infra(String id, String query, String env) {
        com.ripple.infra.InfraIndex ix = engine.infra();
        if (!ix.present()) {
            return error("운영 환경 구성 목록이 없습니다 (project.yaml 의 infra)");
        }
        ObjectNode o = Json.obj();
        ArrayNode hits = o.putArray("results");
        for (com.ripple.infra.InfraIndex.Hit h : ix.search(id, query, env)) {
            ObjectNode x = hits.addObject();
            x.put("kind", h.kind());
            x.put("id", h.id());
            x.put("label", h.label());
            x.put("evidence", h.evidence());
            x.set("detail", Json.valueToTree(h.detail()));
        }
        o.put("evidenceBase", "sample-infra (인프라 영향 evidence 는 이 폴더 기준 '파일:줄')");
        o.set("maintenance", Json.valueToTree(ix.maintenance));
        o.set("configFiles", Json.valueToTree(engine.infraQueries().configFiles()));
        o.put("summary", ix.summary());
        return o;
    }

    private JsonNode readInfraFile(String path, int from, int to) {
        Path p = engine.infra().file(path);
        List<String> lines = Files2.lines(p);
        int a = Math.max(1, from);
        int b = to <= 0 ? Math.min(lines.size(), a + 199) : Math.min(lines.size(), to);
        StringBuilder sb = new StringBuilder();
        for (int i = a; i <= b; i++) {
            sb.append(i).append(": ").append(lines.get(i - 1)).append('\n');
        }
        ObjectNode o = Json.obj();
        o.put("path", path);
        o.put("base", "sample-infra");
        o.put("lineCount", lines.size());
        o.put("content", sb.toString());
        return o;
    }

    private JsonNode requirements(String q) {
        ArrayNode arr = Json.arr();
        for (ArtifactIndex.Requirement r : engine.index().requirements.values()) {
            if (q == null || q.isBlank() || r.id().contains(q) || r.category().contains(q) || r.name().contains(q) || r.text().contains(q)) {
                arr.add(Json.valueToTree(r));
            }
        }
        return arr;
    }

    private JsonNode artifacts(String kind) {
        ArtifactIndex ix = engine.index();
        return switch (kind) {
            case "screens" -> Json.valueToTree(ix.screens.values());
            case "programs" -> Json.valueToTree(ix.programs.values());
            case "tables" -> Json.valueToTree(ix.tables);
            case "testcases" -> Json.valueToTree(ix.testCases.values());
            case "rtm" -> Json.valueToTree(ix.rtm.values());
            case "interfaces" -> Json.valueToTree(ix.interfaces.values());
            case "batches" -> Json.valueToTree(ix.batches.values());
            default -> error("kind 는 screens/programs/tables/testcases/rtm/interfaces/batches 중 하나");
        };
    }

    private JsonNode similarCrs(JsonNode args) {
        String sid = Json.text(args, "sessionId");
        String text = Json.text(args, "text");
        java.util.List<String> types = Json.strings(args, "changeTypes");
        if (sid != null && !sid.isBlank()) {
            Session s = engine.get(sid);
            text = (text == null ? "" : text + " ") + com.ripple.harness.PrecedentFinder.query(s.cr, s.intent == null ? Json.obj() : s.intent);
            if (types.isEmpty() && s.intent != null) {
                types = Json.strings(s.intent, "changeTypes");
            }
        }
        if (text == null || text.isBlank()) {
            return error("sessionId 또는 text 중 하나는 필요합니다");
        }
        int k = Math.max(1, Math.min(10, args.path("k").asInt(5)));
        ArrayNode arr = Json.arr();
        for (com.ripple.knowledge.KnowledgeIndex.Hit h : engine.knowledge().similarCrs(text, types, k)) {
            ObjectNode o = hit(h);
            o.put("actualMd", h.doc().number("actualMd"));
            o.put("risk", String.valueOf(h.doc().meta.getOrDefault("risk", "")));
            o.put("defectsAfter", String.valueOf(h.doc().meta.getOrDefault("defectsAfter", "")));
            o.set("changeTypes", Json.valueToTree(h.doc().strings("changeTypes")));
            o.put("body", h.doc().body().strip());
            arr.add(o);
        }
        ObjectNode o = Json.obj();
        o.put("note", "참고 사례(PRECEDENT)입니다. 인용하려면 evidence·quote 를 그대로 knowledgeRefs 에 넣으세요. 소요 계산은 하네스가 합니다");
        o.set("changeTypes", Json.valueToTree(types));
        o.put("count", arr.size());
        o.set("results", arr);
        return o;
    }

    private JsonNode searchDocs(String query, String type, int k) {
        ArrayNode arr = Json.arr();
        for (com.ripple.knowledge.KnowledgeIndex.Hit h : engine.knowledge().search(query, type, Math.max(1, Math.min(10, k)))) {
            arr.add(hit(h));
        }
        ObjectNode o = Json.obj();
        o.put("query", query);
        o.put("note", "승인(approved) 문서만 검색됩니다. 인용은 quote 를 그대로, 출처는 evidence 를 그대로 쓰세요 (KNOWLEDGE_QUOTE 게이트)");
        o.put("count", arr.size());
        o.set("results", arr);
        return o;
    }

    private static ObjectNode hit(com.ripple.knowledge.KnowledgeIndex.Hit h) {
        ObjectNode o = Json.obj();
        o.put("docId", h.doc().id);
        o.put("type", h.doc().type);
        o.put("title", h.doc().title);
        o.put("score", h.score());
        o.put("evidence", h.evidence());
        o.put("quote", h.quote());
        if (h.source() != null) {
            o.put("source", h.source());   // 원본 파일 위치 — 사람에게 보여 줄 때 ("계약서.pdf 3쪽")
        }
        o.set("matched", Json.valueToTree(h.matched()));
        return o;
    }

    private JsonNode report(String sessionId) {
        Session s = engine.get(sessionId);
        ObjectNode o = Json.obj();
        o.put("sessionId", s.id);
        o.put("reportPath", s.reportPath);
        o.put("markdown", engine.report(sessionId));
        o.set("risk", s.risk);
        o.set("effort", s.effort);
        o.set("coherence", s.coherence);
        if (s.accuracy != null) {
            o.set("accuracy", s.accuracy);
        }
        return o;
    }
}
