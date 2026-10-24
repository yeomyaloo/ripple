package com.ripple.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.util.Map;

/**
 * 추가 소요 참고 범위 — Σ(영향 항목 × 단위 MD) + 산출물 수정 + 회귀 테스트 → 관리·버퍼.
 * 총액은 사람이 확정한다: 단가·금액은 계산하지 않고 비워 둔다.
 */
public final class EffortCalculator {
    private final Map<String, Object> ref;
    private final Map<String, Object> rateCard;

    public EffortCalculator(Map<String, Object> ref, Map<String, Object> rateCard) {
        this.ref = ref;
        this.rateCard = rateCard;
    }

    public ObjectNode calculate(JsonNode intent, JsonNode trace, JsonNode artifacts) {
        ArrayNode lines = Json.arr();
        double min = 0;
        double max = 0;
        Map<String, Object> units = Yaml.map(ref, "units");
        for (JsonNode im : trace.path("impacts")) {
            boolean isNew = im.path("newItem").asBoolean(false);
            String kind = Json.text(im, "kind");
            double[] r = Yaml.range(Yaml.map(units, kind), isNew ? "new" : "change");
            min += r[0];
            max += r[1];
            ObjectNode l = Json.obj();
            l.put("item", kind + " " + Json.text(im, "target"));
            l.put("type", isNew ? "신규" : "수정");
            l.put("min", r[0]);
            l.put("max", r[1]);
            lines.add(l);
        }
        Map<String, Object> art = Yaml.map(ref, "artifacts");
        min += addArtifact(lines, "요구사항 정의서 수정", artifacts.path("requirements").size(), Yaml.range(art, "requirement"));
        max += lastMax(lines);
        min += addArtifact(lines, "화면설계서 수정", artifacts.path("screens").size(), Yaml.range(art, "screenDesign"));
        max += lastMax(lines);
        min += addArtifact(lines, "테스트케이스 수정·수행", artifacts.path("tcs").size(), Yaml.range(art, "testcase"));
        max += lastMax(lines);
        min += addArtifact(lines, "회귀 테스트", artifacts.path("regressionTcs").size(), Yaml.range(ref, "regressionPerTc"));
        max += lastMax(lines);
        double[] buf = Yaml.range(ref, "managementBuffer");
        double subMin = min;
        double subMax = max;
        min = round(min * (1 + buf[0]));
        max = round(max * (1 + buf[1]));
        ObjectNode out = Json.obj();
        out.set("lines", lines);
        out.put("subtotalMin", round(subMin));
        out.put("subtotalMax", round(subMax));
        out.put("bufferMin", buf[0]);
        out.put("bufferMax", buf[1]);
        out.put("min", min);
        out.put("max", max);
        ArrayNode roles = Json.arr();
        for (Object r : Yaml.list(ref, "roles")) {
            double share = Yaml.num(r, "share", 0);
            ObjectNode ro = Json.obj();
            ro.put("id", Yaml.str(r, "id"));
            ro.put("name", Yaml.str(r, "name"));
            ro.put("share", share);
            ro.put("min", round(min * share));
            ro.put("max", round(max * share));
            ro.putNull("unitPricePerMd");
            for (Object rc : Yaml.list(rateCard, "roles")) {
                if (Yaml.str(rc, "id").equals(Yaml.str(r, "id")) && Yaml.str(rc, "unitPricePerMd") != null) {
                    ro.put("unitPricePerMd", Yaml.str(rc, "unitPricePerMd"));
                }
            }
            roles.add(ro);
        }
        out.set("roles", roles);
        boolean external = intent.path("externalSystems").size() > 0;
        out.put("external", external);
        if (external) {
            out.put("externalNote", Yaml.str(ref, "externalNote"));
        }
        ArrayNode basis = Json.arr();
        basis.add(String.format("영향 항목 %d건을 종류별 단위 MD(가정치)로 합산", trace.path("impacts").size()));
        basis.add(String.format("산출물 수정(요구사항 %d, 화면설계 %d, TC %d)과 회귀 TC %d건 포함",
                artifacts.path("requirements").size(), artifacts.path("screens").size(), artifacts.path("tcs").size(),
                artifacts.path("regressionTcs").size()));
        basis.add(String.format("관리·버퍼 %.0f~%.0f%% 가산 → 참고 범위 %.2f~%.2f MD", buf[0] * 100, buf[1] * 100, min, max));
        if (external) {
            basis.add("외부 연계 작업은 범위 밖 — 별도 협의");
        }
        basis.add("단위값은 가정치이며 팀 경험치로 보정 필요. 금액은 담당자가 계약 단가로 확정");
        out.set("basis", basis);
        return out;
    }

    private static double addArtifact(ArrayNode lines, String name, int n, double[] r) {
        ObjectNode l = Json.obj();
        l.put("item", name + " " + n + "건");
        l.put("type", "산출물");
        l.put("min", round(n * r[0]));
        l.put("max", round(n * r[1]));
        lines.add(l);
        return n * r[0];
    }

    private static double lastMax(ArrayNode lines) {
        return lines.get(lines.size() - 1).path("max").asDouble();
    }

    static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
