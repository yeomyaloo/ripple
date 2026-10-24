package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.RippleEngine;
import com.ripple.graph.GraphQueries;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * 영향 후보 품질 — INTENT 키워드(평가용 가정치, 없으면 정답 INTENT)로 그래프 후보를 뽑아 정답 수정 대상과 비교한다.
 * 부작용이 없어(세션을 만들지 않음) verify 와 대시보드가 같이 쓴다.
 */
public final class CandidateQuality {

    public record Row(String crId, int candidates, int enforced, int goldTargets, int inCandidates, int enforcedHit,
                      int enforcedFalse, List<String> missed) {
    }

    public record Result(List<Row> rows, int goldTotal, int inCandidates, int enforcedHit, int enforcedTotal) {
        public double recall() {
            return goldTotal == 0 ? 0 : inCandidates * 1.0 / goldTotal;
        }

        public double enforcedCatchRatio() {
            return goldTotal == 0 ? 0 : enforcedHit * 1.0 / goldTotal;
        }

        public double enforcedPrecision() {
            return enforcedTotal == 0 ? 1.0 : enforcedHit * 1.0 / enforcedTotal;
        }
    }

    private CandidateQuality() {
    }

    public static Result compute(RippleEngine engine, List<String> crIds) {
        Path evalFile = engine.spec.crPath("eval");
        JsonNode eval = Files.exists(evalFile) ? Json.read(evalFile).path("cases") : Json.obj();
        List<Row> rows = new ArrayList<>();
        int goldTotal = 0;
        int inCand = 0;
        int enforcedHit = 0;
        int enforcedTotal = 0;
        for (String id : crIds) {
            Path goldFile = engine.spec.crPath("gold").resolve(id + ".json");
            if (!Files.exists(goldFile)) {
                continue;
            }
            JsonNode gold = Json.read(goldFile);
            JsonNode intent = eval.has(id) ? eval.get(id) : gold.get("intent");
            List<GraphQueries.Candidate> cands = engine.queries().candidates(RippleEngine.intentInput(intent));
            Set<String> keys = new HashSet<>();
            Set<String> enforced = new HashSet<>();
            for (GraphQueries.Candidate c : cands) {
                keys.add(c.key);
                if (c.enforced) {
                    enforced.add(c.key);
                }
            }
            Set<String> goldKeys = new TreeSet<>(Json.strings(gold.path("expected"), "modifyTargets"));
            Set<String> excluded = new HashSet<>();
            gold.path("trace").path("excluded").forEach(x -> excluded.add(x.path("target").asText()));
            int in = 0;
            int enf = 0;
            List<String> missed = new ArrayList<>();
            for (String k : goldKeys) {
                if (keys.contains(k)) {
                    in++;
                } else {
                    missed.add(k);
                }
                if (enforced.contains(k)) {
                    enf++;
                }
            }
            int enfFp = 0;
            for (String k : enforced) {
                if (!goldKeys.contains(k) && !excluded.contains(k) && !excluded.contains(k.substring(k.indexOf(':') + 1))) {
                    enfFp++;
                }
            }
            goldTotal += goldKeys.size();
            inCand += in;
            enforcedHit += enf;
            enforcedTotal += enforced.size();
            rows.add(new Row(id, cands.size(), enforced.size(), goldKeys.size(), in, enf, enfFp, missed));
        }
        return new Result(rows, goldTotal, inCand, enforcedHit, enforcedTotal);
    }
}
