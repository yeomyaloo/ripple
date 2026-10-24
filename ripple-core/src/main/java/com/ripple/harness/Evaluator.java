package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.Gates;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

/** 정답셋(cr/gold) 대비 정확도 — 영향 범위 정밀도·재현율, 범위·위험도 일치, 산출물 매핑 TP/FP/FN. */
public final class Evaluator {

    public ObjectNode evaluate(Session s, JsonNode gold) {
        JsonNode exp = gold.path("expected");
        Set<String> goldTargets = new TreeSet<>(Json.strings(exp, "modifyTargets"));
        Set<String> got = new TreeSet<>();
        for (JsonNode im : s.trace.path("impacts")) {
            if (!im.path("newItem").asBoolean(false)) {
                got.add(Gates.key(im));
            }
        }
        Set<String> tp = new HashSet<>(got);
        tp.retainAll(goldTargets);
        ObjectNode out = Json.obj();
        out.put("impactPrecision", ratio(tp.size(), got.size()));
        out.put("impactRecall", ratio(tp.size(), goldTargets.size()));
        out.put("scopeMatch", exp.path("scope").asText().equals(Json.text(s.scope, "decision")));
        out.put("riskMatch", exp.path("risk").asText().equals(Json.text(s.risk, "level")));
        out.put("goldRisk", exp.path("risk").asText());
        Set<String> ga = new TreeSet<>();
        Set<String> ma = new TreeSet<>();
        for (String k : new String[]{"requirements", "screens", "tcs"}) {
            exp.path("artifacts").path(k).forEach(x -> ga.add(k + ":" + x.asText()));
            s.artifacts.path(k).forEach(x -> ma.add(k + ":" + x.asText()));
        }
        Set<String> atp = new HashSet<>(ma);
        atp.retainAll(ga);
        out.put("artifactTp", atp.size());
        out.put("artifactFp", ma.size() - atp.size());
        out.put("artifactFn", ga.size() - atp.size());
        return out;
    }

    static double ratio(int a, int b) {
        return b == 0 ? 1.0 : Math.round(a * 100.0 / b) / 100.0;
    }
}
