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
    private final RippleEngine engine;
    private final String mode;

    public RippleTools(RippleEngine engine, String mode) {
        this.engine = engine;
        this.mode = mode;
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

    public JsonNode call(String name, JsonNode args) {
        try {
            return switch (name) {
                case "ripple_list_crs" -> listCrs();
                case "ripple_start_session" -> start(Json.text(args, "crId"));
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

    private JsonNode start(String crId) {
        Session s = engine.start(crId, mode);
        ObjectNode o = status(s);
        o.set("cr", s.cr);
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
        o.put("instruction", s.isComplete() ? "분석 완료 — ripple_get_report" : engine.spec.promptFor(s.phase));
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
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : s.filter(Files::isRegularFile).filter(x -> !Files2.slash(root.relativize(x)).startsWith("target/"))
                    .filter(x -> !x.toString().endsWith("data.sql")).sorted().toList()) {
                List<String> lines = Files2.lines(p);
                for (int i = 0; i < lines.size() && arr.size() < 50; i++) {
                    if (lines.get(i).contains(q)) {
                        arr.add(Files2.slash(root.relativize(p)) + ":" + (i + 1) + "  " + lines.get(i).trim());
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
            default -> error("kind 는 screens/programs/tables/testcases/rtm 중 하나");
        };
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
