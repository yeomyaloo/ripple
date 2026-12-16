package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.spec.ProjectSetup;
import com.ripple.spec.RulesEditor;
import com.ripple.spec.Spec;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/** 단가·공수 기준 고치기 — 걸리면 아무것도 쓰지 않고, 맡은 구역만 바꾸고, 전 파일을 남기고, 규칙 버전이 바뀐다. */
public class RulesEditorTest {
    private static Spec project() throws Exception {
        Path root = Files.createTempDirectory("rules").resolve("p");
        Spec base = TestSupport.spec();
        ProjectSetup.create(root, "단가 시험", base.sourceRoot().toString(), null, base.root.resolve("ripple-spec"));
        return new Spec(root);
    }

    /** 화면이 보내는 모양 — 지금 값에서 시작해 고칠 것만 고친다 */
    private static ObjectNode body(Spec spec) {
        JsonNode v = RulesEditor.view(spec);
        ObjectNode b = Json.obj();
        b.set("rates", v.path("rates").deepCopy());
        ObjectNode e = (ObjectNode) v.path("effort").deepCopy();
        ObjectNode shares = e.putObject("shares");
        v.path("effort").path("roles").forEach(r -> shares.put(r.path("id").asText(), r.path("share").asDouble()));
        b.set("effort", e);
        return b;
    }

    @Test
    public void 걸리는_값이_하나라도_있으면_아무것도_쓰지_않는다() throws Exception {
        Spec spec = project();
        Path dir = spec.root.resolve("ripple-spec/rules");
        String rate = Files.readString(dir.resolve("rate-card.yaml"));
        String effort = Files.readString(dir.resolve("effort-reference.yaml"));
        ObjectNode b = body(spec);
        ((ObjectNode) b.path("rates").path("unitPrices")).put("DEV", 700000);                       // 이건 멀쩡한 값
        ((ObjectNode) b.path("effort").path("units").path("SOURCE")).set("change", Json.arr().add(2.0).add(0.5));   // 최소 > 최대
        ((ObjectNode) b.path("effort").path("shares")).put("DEV", 0.9);                             // 합 125%
        ((ObjectNode) b.path("rates")).put("offHoursPremium", -0.1);
        ObjectNode r = RulesEditor.save(spec, b, spec.root.resolve("work"), "t1");
        assertFalse(r.path("ok").asBoolean());
        String errs = r.path("errors").toString();
        assertTrue(errs, errs.contains("최소가 최대보다 큽니다"));
        assertTrue(errs, errs.contains("합이 100% 여야 합니다"));
        assertTrue(errs, errs.contains("야간·휴일 할증"));
        assertEquals(rate, Files.readString(dir.resolve("rate-card.yaml")));
        assertEquals(effort, Files.readString(dir.resolve("effort-reference.yaml")));
        assertFalse(Files.exists(spec.root.resolve("work/rules-history")));
    }

    @Test
    public void 고친_값만_바뀌고_나머지와_주석은_그대로다() throws Exception {
        Spec spec = project();
        Path dir = spec.root.resolve("ripple-spec/rules");
        String effortBefore = Files.readString(dir.resolve("effort-reference.yaml"));
        ObjectNode b = body(spec);
        ((ObjectNode) b.path("rates").path("unitPrices")).put("DEV", 700000);
        ((ObjectNode) b.path("rates").path("unitPrices")).putNull("QA");
        ((ObjectNode) b.path("effort").path("units").path("SCREEN")).set("change", Json.arr().add(0.5).add(1.5));
        ((ObjectNode) b.path("effort")).set("managementBuffer", Json.arr().add(0.15).add(0.25));
        ((ObjectNode) b.path("effort").path("shares")).put("DEV", 0.6).put("QA", 0.25);
        ObjectNode r = RulesEditor.save(spec, b, spec.root.resolve("work"), "t2");
        assertTrue(r.toString(), r.path("ok").asBoolean());
        String changed = r.path("changed").toString();
        assertTrue(changed, changed.contains("단가 개발: 550,000 원 → 700,000 원"));
        assertTrue(changed, changed.contains("단가 테스트: 450,000 원 → (비움)"));
        assertTrue(changed, changed.contains("관리·여유: 10%~20% → 15%~25%"));
        assertTrue(changed, changed.contains("화면 고칠 때 (MD): 0.3~1.0 → 0.5~1.5"));
        assertTrue(changed, changed.contains("역할 배분 개발: 65% → 60%"));
        assertEquals(changed, 6, r.path("changed").size());

        Spec next = new Spec(spec.root);
        assertNotEquals("규칙 버전이 바뀐다", spec.specHash, next.specHash);
        assertEquals(0.5, Yaml.range(Yaml.map(Yaml.map(next.effortReference, "units"), "SCREEN"), "change")[0], 1e-9);
        assertEquals(0.25, Yaml.range(Yaml.map(Yaml.map(next.effortReference, "units"), "SOURCE"), "change")[0], 1e-9);
        assertEquals(700000, ((Number) Yaml.map(Yaml.map(next.rateCard, "reference"), "unitPrices").get("DEV")).intValue());
        assertEquals(null, Yaml.map(Yaml.map(next.rateCard, "reference"), "unitPrices").get("QA"));
        // 인프라 단위·주석·현장 문서 연결은 손대지 않는다
        String effortAfter = Files.readString(dir.resolve("effort-reference.yaml"));
        assertEquals(effortBefore.substring(effortBefore.indexOf("externalNote")), effortAfter.substring(effortAfter.indexOf("externalNote")));
        assertTrue(effortAfter.startsWith(effortBefore.substring(0, effortBefore.indexOf("units:"))));
        // 단가표의 roles(확정 단가)는 비어 있는 그대로 — 금액 확정은 변경요청마다 담당자가 한다
        assertTrue(Files.readString(dir.resolve("rate-card.yaml")).contains("{id: DEV, name: 개발, unitPricePerMd: null}"));
        // 전 파일을 남긴다
        assertTrue(Files.readString(spec.root.resolve("work/rules-history/t2-effort-reference.yaml")).equals(effortBefore));
        // 같은 값을 다시 저장하면 바뀐 것이 없다
        ObjectNode again = RulesEditor.save(next, body(next), spec.root.resolve("work"), "t3");
        assertTrue(again.path("ok").asBoolean());
        assertEquals(again.toString(), 0, again.path("changed").size());
        assertFalse(Files.exists(spec.root.resolve("work/rules-history/t3-effort-reference.yaml")));
    }
}
