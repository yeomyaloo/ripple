package com.ripple.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.RippleEngine;
import com.ripple.tools.RippleTools;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * API 모드 — Anthropic Messages API 로 같은 도구·같은 엔진을 자동 실행한다.
 * 키는 환경변수 ANTHROPIC_API_KEY 로만 받는다. 토큰 사용량은 work/api-runs.jsonl 에 기록.
 */
public final class ApiOrchestrator {
    private final RippleEngine engine;
    private final RippleTools tools;
    private final Map<String, Object> cfg;
    private final String key;
    private final String endpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();

    public ApiOrchestrator(RippleEngine engine) {
        this(engine, System.getenv("ANTHROPIC_API_KEY"), null);
    }

    /** 키·주소를 직접 넣는 생성자 — 동등성 시험에서 가짜 API 서버를 붙일 때 쓴다. endpoint 가 null 이면 api.yaml 값. */
    public ApiOrchestrator(RippleEngine engine, String key, String endpoint) {
        this.engine = engine;
        this.tools = new RippleTools(engine, "api");
        this.cfg = engine.spec.api;
        this.key = key;
        this.endpoint = endpoint != null ? endpoint : Yaml.str(cfg, "endpoint");
    }

    /** 모델 — 환경변수 RIPPLE_MODEL 이 있으면 그것, 없으면 api.yaml */
    private String model() {
        String m = System.getenv("RIPPLE_MODEL");
        return m != null && !m.isBlank() ? m.strip() : Yaml.str(cfg, "model");
    }

    public JsonNode run(String crId) throws Exception {
        if (key == null || key.isBlank()) {
            throw new IllegalStateException("ANTHROPIC_API_KEY 환경변수가 없습니다. 키 없이 시험하려면 채팅 모드(ripple.jar mcp)를 쓰세요.");
        }
        ArrayNode toolDefs = Json.arr();
        for (JsonNode d : tools.definitions()) {
            ObjectNode t = Json.obj();
            t.put("name", d.path("name").asText());
            t.put("description", d.path("description").asText());
            t.set("input_schema", d.path("inputSchema"));
            toolDefs.add(t);
        }
        ArrayNode messages = Json.arr();
        ObjectNode first = messages.addObject();
        first.put("role", "user");
        // CR 번호(또는 요청서 파일)면 그 CR 로, 아니면 사용자 문장 그대로 요청서 초안부터 시작한다
        boolean crRef = crId.strip().matches("(?i)CR-\\d+") || crId.strip().matches("(?i).+\\.(json|xlsx)");
        String what = crRef ? crId.strip() + " 의 영향도 분석을 하세요. ripple_start_session 으로 시작하고"
                : "고객 변경 요청입니다: \"" + crId.strip() + "\" — 이 문장을 그대로 ripple_start_session 의 request 로 넘겨 시작하고";
        first.put("content", what + ", 각 단계 instruction 을 따라 "
                + "ripple_submit 으로 제출하세요. 거부되면 사유를 읽고 고쳐서 다시 제출하세요. 분석서가 완성되면 끝냅니다.");
        long t0 = System.currentTimeMillis();
        int inTok = 0;
        int outTok = 0;
        int pendingIn = 0;
        int pendingOut = 0;
        int turns = 0;
        String sessionId = null;
        boolean done = false;
        int maxTurns = (int) Yaml.num(cfg, "maxTurns", 40);
        while (turns < maxTurns && !done) {
            turns++;
            ObjectNode body = Json.obj();
            body.put("model", model());
            body.put("max_tokens", (int) Yaml.num(cfg, "maxTokens", 4096));
            body.put("temperature", Yaml.num(cfg, "temperature", 0));
            body.put("system", engine.spec.prompts.get("system"));
            body.set("tools", toolDefs);
            body.set("messages", messages);
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofMinutes(5))
                    .header("x-api-key", key)
                    .header("anthropic-version", Yaml.str(cfg, "anthropicVersion"))
                    .header("content-type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(Json.compact(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() / 100 != 2) {
                throw new IllegalStateException("API 오류 " + resp.statusCode() + ": " + resp.body());
            }
            JsonNode r = Json.parse(resp.body());
            inTok += r.path("usage").path("input_tokens").asInt();
            outTok += r.path("usage").path("output_tokens").asInt();
            pendingIn += r.path("usage").path("input_tokens").asInt();
            pendingOut += r.path("usage").path("output_tokens").asInt();
            String phaseBefore = sessionId == null ? null : engine.get(sessionId).phase;
            ObjectNode assistant = messages.addObject();
            assistant.put("role", "assistant");
            assistant.set("content", r.path("content"));
            ArrayNode results = Json.arr();
            for (JsonNode block : r.path("content")) {
                if (!"tool_use".equals(block.path("type").asText())) {
                    continue;
                }
                JsonNode out = tools.call(block.path("name").asText(), block.path("input"));
                if (out.has("sessionId") && sessionId == null) {
                    sessionId = out.path("sessionId").asText();
                }
                if (out.path("completed").asBoolean(false)) {
                    done = true;
                }
                ObjectNode tr = results.addObject();
                tr.put("type", "tool_result");
                tr.put("tool_use_id", block.path("id").asText());
                tr.put("content", Json.pretty(out));
                if (out.has("error") || (out.has("accepted") && !out.path("accepted").asBoolean())) {
                    tr.put("is_error", true);
                }
            }
            // 실제 토큰 수를 단계별로 남긴다 — 분석 번호를 알게 된 뒤부터 (첫 응답 분은 모아 두었다가 함께)
            if (sessionId != null) {
                engine.usage().api(engine.timestamp(), sessionId, phaseBefore == null ? "INTENT" : phaseBefore, pendingIn, pendingOut);
                pendingIn = 0;
                pendingOut = 0;
            }
            if (results.isEmpty()) {
                break;
            }
            ObjectNode user = messages.addObject();
            user.put("role", "user");
            user.set("content", results);
        }
        ObjectNode run = Json.obj();
        run.put("crId", crId);
        run.put("sessionId", sessionId);
        run.put("model", model());
        run.put("turns", turns);
        run.put("inputTokens", inTok);
        run.put("outputTokens", outTok);
        run.put("elapsedMs", System.currentTimeMillis() - t0);
        run.put("completed", done);
        run.put("specHash", engine.spec.specHash);
        Files2.append(engine.workDir.resolve("api-runs.jsonl"), Json.compact(run) + "\n");
        return run;
    }
}
