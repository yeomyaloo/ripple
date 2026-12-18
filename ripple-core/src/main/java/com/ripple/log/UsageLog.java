package com.ripple.log;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 사용량 기록 work/usage.jsonl — AI 와 주고받은 양을 단계별로 남긴다.
 * <ul>
 *   <li>도구 호출마다 한 줄: AI 가 보낸 글자 수(인자), 리플이 돌려준 글자 수(결과). 채팅·API·명령줄 공통</li>
 *   <li>API 방식은 응답마다 한 줄 더: 실제 입력·출력 토큰 수 (API 가 알려 준 값)</li>
 * </ul>
 * 채팅 방식(Claude Code)은 리플이 실제 토큰 수를 볼 수 없다. 그래서 글자 수를 그대로 남기고,
 * 토큰은 범위로만 어림한다 (글자 수 ÷ 3.5 ~ ÷ 1.5 — 영문·JSON 은 한 토큰에 글자가 많고 한글은 적다).
 * 어림은 리플이 준 도구 결과만 센다. AI 가 스스로 쓴 생각·답변, 시스템 지시문, 대화가 길어지며 다시 읽는 양은 들어가지 않는다.
 */
public final class UsageLog {
    /** 토큰 어림의 나눗수 — 적게 잡을 때, 많이 잡을 때 */
    public static final double CHARS_PER_TOKEN_HIGH = 3.5;
    public static final double CHARS_PER_TOKEN_LOW = 1.5;

    private final Path file;

    public UsageLog(Path workDir) {
        this.file = workDir.resolve("usage.jsonl");
    }

    public Path file() {
        return file;
    }

    /** 도구 호출 한 번. */
    public void tool(String ts, String sessionId, String phase, String tool, int charsFromAi, int charsToAi) {
        ObjectNode o = Json.obj();
        o.put("ts", ts);
        o.put("kind", "tool");
        o.put("sessionId", sessionId);
        o.put("phase", phase);
        o.put("tool", tool);
        o.put("charsFromAi", charsFromAi);
        o.put("charsToAi", charsToAi);
        Files2.append(file, Json.compact(o) + "\n");
    }

    /** API 응답 한 번 — 실제 토큰 수. */
    public void api(String ts, String sessionId, String phase, int inputTokens, int outputTokens) {
        api(ts, sessionId, phase, inputTokens, outputTokens, 0, 0);
    }

    /** 캐시를 쓴 응답 — inputTokens 는 정가로 낸 입력, cacheRead 는 캐시에서 읽은 입력, cacheWrite 는 캐시에 새로 적은 입력. */
    public void api(String ts, String sessionId, String phase, int inputTokens, int outputTokens, int cacheReadTokens, int cacheWriteTokens) {
        ObjectNode o = Json.obj();
        o.put("ts", ts);
        o.put("kind", "api");
        o.put("sessionId", sessionId);
        o.put("phase", phase);
        o.put("inputTokens", inputTokens);
        o.put("outputTokens", outputTokens);
        if (cacheReadTokens > 0 || cacheWriteTokens > 0) {
            o.put("cacheReadTokens", cacheReadTokens);
            o.put("cacheWriteTokens", cacheWriteTokens);
        }
        Files2.append(file, Json.compact(o) + "\n");
    }

    /** 분석 한 건의 사용량 — 단계별·도구별 합계. */
    public ObjectNode summary(String sessionId) {
        Map<String, long[]> phases = new LinkedHashMap<>();   // 호출, AI→리플 글자, 리플→AI 글자, 입력 토큰, 출력 토큰, API 응답 수, 캐시 읽기, 캐시 쓰기
        Map<String, long[]> tools = new LinkedHashMap<>();    // 호출, 리플→AI 글자
        long[] total = new long[8];
        if (Files.exists(file)) {
            for (String line : Files2.lines(file)) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode n = Json.parse(line);
                if (!sessionId.equals(n.path("sessionId").asText())) {
                    continue;
                }
                long[] p = phases.computeIfAbsent(n.path("phase").asText("—"), k -> new long[8]);
                if ("api".equals(n.path("kind").asText())) {
                    add(p, total, 3, n.path("inputTokens").asLong());
                    add(p, total, 4, n.path("outputTokens").asLong());
                    add(p, total, 5, 1);
                    add(p, total, 6, n.path("cacheReadTokens").asLong());
                    add(p, total, 7, n.path("cacheWriteTokens").asLong());
                } else {
                    add(p, total, 0, 1);
                    add(p, total, 1, n.path("charsFromAi").asLong());
                    add(p, total, 2, n.path("charsToAi").asLong());
                    long[] t = tools.computeIfAbsent(n.path("tool").asText(), k -> new long[2]);
                    t[0]++;
                    t[1] += n.path("charsToAi").asLong();
                }
            }
        }
        ObjectNode o = Json.obj();
        o.put("sessionId", sessionId);
        ArrayNode byPhase = o.putArray("byPhase");
        phases.forEach((k, v) -> row(byPhase.addObject().put("phase", k), v));
        ArrayNode byTool = o.putArray("byTool");
        tools.forEach((k, v) -> byTool.addObject().put("tool", k).put("calls", v[0]).put("charsToAi", v[1]));
        row(o.putObject("total"), total);
        o.put("measured", total[5] > 0);
        o.put("note", total[5] > 0
                ? "토큰 수는 API 가 알려 준 실제 값입니다."
                : "채팅 방식은 실제 토큰 수를 알 수 없어 리플이 준 글자 수로 어림했습니다 (÷3.5 ~ ÷1.5). AI 가 쓴 생각·답변과 대화를 다시 읽는 양은 들어 있지 않습니다.");
        return o;
    }

    private static void add(long[] phase, long[] total, int i, long v) {
        phase[i] += v;
        total[i] += v;
    }

    private static void row(ObjectNode o, long[] v) {
        o.put("toolCalls", v[0]);
        o.put("charsFromAi", v[1]);
        o.put("charsToAi", v[2]);
        o.put("estTokensToAiMin", Math.round(v[2] / CHARS_PER_TOKEN_HIGH));
        o.put("estTokensToAiMax", Math.round(v[2] / CHARS_PER_TOKEN_LOW));
        if (v[5] > 0) {
            o.put("inputTokens", v[3]);
            o.put("outputTokens", v[4]);
            o.put("apiResponses", v[5]);
            if (v[6] > 0 || v[7] > 0) {
                o.put("cacheReadTokens", v[6]);
                o.put("cacheWriteTokens", v[7]);
            }
        }
    }
}
