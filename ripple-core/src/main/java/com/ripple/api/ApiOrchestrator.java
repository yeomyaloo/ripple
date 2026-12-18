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
        ObjectNode firstText = first.putArray("content").addObject();
        firstText.put("type", "text");
        // CR 번호(또는 요청서 파일)면 그 CR 로, 아니면 사용자 문장 그대로 요청서 초안부터 시작한다
        boolean crRef = crId.strip().matches("(?i)CR-\\d+") || crId.strip().matches("(?i).+\\.(json|xlsx)");
        String what = crRef ? crId.strip() + " 의 영향도 분석을 하세요. ripple_start_session 으로 시작하고"
                : "고객 변경 요청입니다: \"" + crId.strip() + "\" — 이 문장을 그대로 ripple_start_session 의 request 로 넘겨 시작하고";
        firstText.put("text", what + ", 각 단계 instruction 을 따라 "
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
        int maxTokens = (int) Yaml.num(cfg, "maxTokens", 16000);
        // temperature 는 설정에 적혀 있을 때만 보낸다 — 요즘 모델은 기본값이 아닌 값을 400 으로 거부한다
        boolean sendTemperature = cfg.containsKey("temperature");
        String effort = Yaml.str(cfg, "effort");
        int cacheRead = 0;
        int cacheWrite = 0;
        int pendingRead = 0;
        int pendingWrite = 0;
        int truncated = 0;
        String stopReason = null;
        ArrayNode notes = Json.arr();
        while (turns < maxTurns && !done) {
            turns++;
            markCacheBreakpoint(messages);
            JsonNode r;
            int budget = maxTokens;
            while (true) {
                ObjectNode body = Json.obj();
                body.put("model", model());
                body.put("max_tokens", budget);
                if (sendTemperature) {
                    body.put("temperature", Yaml.num(cfg, "temperature", 0));
                }
                if (effort != null && !effort.isBlank()) {
                    body.putObject("output_config").put("effort", effort.strip());
                }
                // 도구 정의 + 고정 지시문은 매 응답마다 똑같다 — 캐시 지점을 찍어 두 번째 응답부터는 싼 값(읽기)으로 다시 읽힌다
                ObjectNode sys = body.putArray("system").addObject();
                sys.put("type", "text");
                sys.put("text", engine.spec.prompts.get("system"));
                sys.putObject("cache_control").put("type", "ephemeral");
                body.set("tools", toolDefs);
                body.set("messages", messages);
                HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                        .timeout(Duration.ofMinutes(10))
                        .header("x-api-key", key)
                        .header("anthropic-version", Yaml.str(cfg, "anthropicVersion"))
                        .header("content-type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(Json.compact(body), StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 400 && sendTemperature && resp.body().contains("temperature")) {
                    // 이 모델은 temperature 를 받지 않는다 — 빼고 같은 요청을 다시 보낸다 (거부된 요청은 과금되지 않는다)
                    sendTemperature = false;
                    notes.add("이 모델이 temperature 설정을 받지 않아 빼고 보냈습니다 (ripple-spec/api.yaml 에서 지우세요)");
                    continue;
                }
                if (resp.statusCode() / 100 != 2) {
                    throw new IllegalStateException("API 오류 " + resp.statusCode() + ": " + resp.body());
                }
                r = Json.parse(resp.body());
                JsonNode u = r.path("usage");
                inTok += u.path("input_tokens").asInt();
                outTok += u.path("output_tokens").asInt();
                cacheRead += u.path("cache_read_input_tokens").asInt();
                cacheWrite += u.path("cache_creation_input_tokens").asInt();
                pendingIn += u.path("input_tokens").asInt();
                pendingOut += u.path("output_tokens").asInt();
                pendingRead += u.path("cache_read_input_tokens").asInt();
                pendingWrite += u.path("cache_creation_input_tokens").asInt();
                stopReason = r.path("stop_reason").asText(null);
                if ("max_tokens".equals(stopReason) && budget < MAX_TOKENS_CEILING) {
                    // 답이 길이 한도에 걸려 잘렸다 — 잘린 답은 버리고 한도를 올려 같은 차례를 다시 받는다
                    truncated++;
                    budget = Math.min(budget * 2, MAX_TOKENS_CEILING);
                    continue;
                }
                break;
            }
            String phaseBefore = sessionId == null ? null : engine.get(sessionId).phase;
            if ("max_tokens".equals(stopReason) || "refusal".equals(stopReason)) {
                // 잘린 답·거절한 답의 도구 호출은 실행하지 않는다 (반쯤 온 입력으로 제출하지 않는다)
                notes.add("max_tokens".equals(stopReason)
                        ? "답이 길이 한도(" + budget + " 토큰)에서도 잘려 멈췄습니다 — api.yaml 의 maxTokens 를 올리세요"
                        : "AI 가 이 요청에 답하기를 거절해 멈췄습니다");
                if (sessionId != null) {
                    engine.usage().api(engine.timestamp(), sessionId, phaseBefore == null ? "INTENT" : phaseBefore, pendingIn, pendingOut, pendingRead, pendingWrite);
                }
                break;
            }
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
                tr.put("content", Json.compact(out));   // 들여쓰기 없이 — 같은 내용에 토큰을 덜 쓴다
                if (out.has("error") || (out.has("accepted") && !out.path("accepted").asBoolean())) {
                    tr.put("is_error", true);
                }
            }
            // 실제 토큰 수를 단계별로 남긴다 — 분석 번호를 알게 된 뒤부터 (첫 응답 분은 모아 두었다가 함께)
            if (sessionId != null) {
                engine.usage().api(engine.timestamp(), sessionId, phaseBefore == null ? "INTENT" : phaseBefore, pendingIn, pendingOut, pendingRead, pendingWrite);
                pendingIn = 0;
                pendingOut = 0;
                pendingRead = 0;
                pendingWrite = 0;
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
        // 캐시로 다시 읽은 입력(정가의 약 1/10)과 캐시에 새로 적은 입력(정가의 약 1.25배) — inputTokens 에는 들어 있지 않다
        run.put("cacheReadTokens", cacheRead);
        run.put("cacheWriteTokens", cacheWrite);
        run.put("stopReason", stopReason);
        if (truncated > 0) {
            run.put("truncatedRetries", truncated);
        }
        if (!notes.isEmpty()) {
            run.set("notes", notes);
        }
        run.put("elapsedMs", System.currentTimeMillis() - t0);
        run.put("completed", done);
        run.put("specHash", engine.spec.specHash);
        Files2.append(engine.workDir.resolve("api-runs.jsonl"), Json.compact(run) + "\n");
        return run;
    }

    /** 답이 잘렸을 때 올려 보는 길이 한도의 끝 */
    private static final int MAX_TOKENS_CEILING = 32000;

    /**
     * 대화의 맨 끝 블록에 캐시 지점을 찍는다 (앞 차례에 찍은 것은 지운다 — 지점은 요청당 4개까지).
     * 대화는 뒤에 붙기만 하므로, 다음 응답은 여기까지를 캐시에서 읽고 새로 붙은 부분만 정가로 낸다.
     */
    static void markCacheBreakpoint(ArrayNode messages) {
        for (JsonNode m : messages) {
            if (m.path("content").isArray()) {
                for (JsonNode b : m.path("content")) {
                    if (b.isObject() && "user".equals(m.path("role").asText())) {
                        ((ObjectNode) b).remove("cache_control");
                    }
                }
            }
        }
        JsonNode last = messages.get(messages.size() - 1).path("content");
        if (last.isArray() && !last.isEmpty()) {
            ((ObjectNode) last.get(last.size() - 1)).putObject("cache_control").put("type", "ephemeral");
        }
    }
}
