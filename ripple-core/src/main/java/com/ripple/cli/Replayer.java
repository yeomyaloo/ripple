package com.ripple.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;

/** 정답셋 재생 — 에이전트 단계에 정답(gold)을 넣고 하네스 전 단계를 실제로 실행한다. */
public final class Replayer {
    public static final String[] AGENT_PHASES = {"INTENT", "TRACE", "SCOPE", "IMPROVE"};

    private Replayer() {
    }

    public static JsonNode gold(RippleEngine engine, String crId) {
        Path p = engine.spec.crPath("gold").resolve(crId + ".json");
        if (!Files.exists(p)) {
            throw new IllegalArgumentException("정답셋이 없습니다: " + p);
        }
        return Json.read(p);
    }

    public static Session replay(RippleEngine engine, String crId, String mode) {
        JsonNode gold = gold(engine, crId);
        Session s = engine.start(crId, mode);
        for (String phase : AGENT_PHASES) {
            SubmitResult r = engine.submit(s.id, phase, gold.get(phase.toLowerCase()));
            if (!r.accepted) {
                throw new IllegalStateException(crId + " " + phase + " 재생 거부: " + r.errors);
            }
        }
        return engine.get(s.id);
    }
}
