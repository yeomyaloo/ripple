package com.ripple.log;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.Session;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.nio.file.Path;

/** 지표 work/metrics.jsonl — 세션 완료마다 한 줄. */
public final class Metrics {
    private final Path file;

    public Metrics(Path workDir) {
        this.file = workDir.resolve("metrics.jsonl");
    }

    public void record(Session s, String ts) {
        ObjectNode m = Json.obj();
        m.put("ts", ts);
        m.put("sessionId", s.id);
        m.put("crId", s.crId);
        m.put("mode", s.mode);
        m.put("specHash", s.specHash);
        m.put("durationMs", s.durationMillis);
        m.put("submissions", s.submissions);
        m.put("rejections", s.totalRejections());
        m.set("rejectionsByPhase", Json.valueToTree(s.rejections));
        m.put("scope", Json.text(s.scope, "decision"));
        m.put("risk", s.risk.path("level").asText());
        m.put("riskScore", s.risk.path("score").asInt());
        m.put("impacts", s.trace.path("impacts").size());
        m.put("excluded", s.trace.path("excluded").size());
        int l3 = 0;
        int existing = 0;
        var it = s.evidenceLevels.fields();
        while (it.hasNext()) {
            String level = it.next().getValue().asText();
            if (!"NEW".equals(level)) {
                existing++;
                if ("L3".equals(level)) {
                    l3++;
                }
            }
        }
        m.put("graphConfirmedRatio", existing == 0 ? 0 : Math.round(l3 * 100.0 / existing) / 100.0);
        m.put("blanks", s.coherence.path("blanks").asInt());
        m.put("coherenceWarnings", s.coherence.path("warnings").size());
        m.put("effortMin", s.effort.path("min").asDouble());
        m.put("effortMax", s.effort.path("max").asDouble());
        if (s.accuracy != null) {
            m.set("accuracy", s.accuracy);
        }
        Files2.append(file, Json.compact(m) + "\n");
    }

    public Path file() {
        return file;
    }
}
