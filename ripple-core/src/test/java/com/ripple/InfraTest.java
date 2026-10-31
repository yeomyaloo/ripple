package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

/** 인프라·보안 CR — 운영 환경 구성 목록 후보·게이트, 서비스 중단·외부 비용·역할, 일정(긴급·동결), 앱 CR 무영향. */
public class InfraTest {

    @Test
    public void 구성_목록을_읽고_구성요소가_설치된_서버를_필수_후보로_낸다() {
        RippleEngine e = TestSupport.engine();
        assertTrue(e.infra().present());
        assertEquals(12, e.infra().servers.size());
        JsonNode gold = Replayer.gold(e, "CR-016");
        Set<String> enforced = new HashSet<>();
        e.allCandidates(gold.get("intent")).stream().filter(c -> c.enforced).forEach(c -> enforced.add(c.key));
        assertTrue(enforced.containsAll(Set.of("components:TOMCAT_EMBED", "servers:PRD-WAS-01", "servers:PRD-WAS-02",
                "servers:STG-WAS-01", "servers:DEV-ALL-01", "sources:pom.xml")));
        assertFalse("웹 서버에는 내장 Tomcat 이 없다", enforced.contains("servers:PRD-WEB-01"));
    }

    @Test
    public void 없는_구성요소와_없는_줄은_거부한다() {
        RippleEngine e = TestSupport.engine();
        JsonNode gold = Replayer.gold(e, "CR-016");
        Session s = e.start("CR-016", "test");
        ObjectNode bad = gold.get("intent").deepCopy();
        ((ArrayNode) bad.get("infraComponents")).add("TOMCAT_STANDALONE");
        SubmitResult r = e.submit(s.id, "INTENT", bad);
        assertFalse(r.accepted);
        assertTrue(r.errors.get(0), r.errors.get(0).startsWith("[INFRA_REF]"));
        assertTrue(e.submit(s.id, "INTENT", gold.get("intent")).accepted);

        ObjectNode trace = gold.get("trace").deepCopy();
        ArrayNode imps = (ArrayNode) trace.get("impacts");
        ((ObjectNode) imps.get(2)).put("evidence", "inventory.yaml:9999");
        imps.remove(imps.size() - 1);   // DEV-ALL-01 누락 (필수 후보)
        r = e.submit(s.id, "TRACE", trace);
        assertFalse(r.accepted);
        assertTrue(r.errors.toString(), r.errors.stream().anyMatch(x -> x.startsWith("[EVIDENCE_VALID]") && x.contains("inventory.yaml")));
        assertTrue(r.errors.toString(), r.errors.stream().anyMatch(x -> x.startsWith("[CANDIDATE_COVERAGE]") && x.contains("DEV-ALL-01")));
        assertTrue(e.submit(s.id, "TRACE", gold.get("trace")).accepted);
    }

    @Test
    public void 단독_운영_DB_는_전환_중단을_계산하고_위험도를_올린다() {
        Session s = Replayer.replay(TestSupport.engine(), "CR-019", "test");
        assertTrue(s.infra.path("downtime").path("required").asBoolean());
        assertEquals(10, s.infra.path("downtime").path("minutes").asInt());
        assertEquals("HIGH", s.risk.path("level").asText());
        assertEquals(3, factor(s, "SERVICE_DOWNTIME"));
        assertEquals(2, factor(s, "ROLLBACK_DIFFICULTY"));
        assertTrue(s.artifacts.path("tcs").toString().contains("TC-INF-003"));
        assertTrue(s.artifacts.path("regressionTcs").toString().contains("TC-INF-001"));
        assertTrue(s.effort.path("lines").toString().contains("리허설"));
        assertTrue(s.coherence.path("warnings").toString().contains("C11"));
    }

    @Test
    public void 인증서_교체는_외부_비용을_남기고_앱과_무관하면_개발_몫이_없다() {
        Session s = Replayer.replay(TestSupport.engine(), "CR-017", "test");
        assertFalse(s.infra.path("downtime").path("required").asBoolean());
        assertTrue(s.effort.path("externalCosts").toString().contains("인증서"));
        Set<String> roles = new HashSet<>();
        s.effort.path("roles").forEach(r -> roles.add(r.path("id").asText()));
        assertEquals(Set.of("INFRA", "QA", "PM"), roles);
        assertEquals("SECURITY", s.infra.path("category").asText());
    }

    @Test
    public void 긴급_보안은_평일_야간_반영_증설은_변경_동결을_피한다() {
        RippleEngine e = TestSupport.engine();
        Session sec = Replayer.replay(e, "CR-016", "test");
        assertTrue(sec.schedule.path("emergency").asBoolean());
        assertEquals("2026-10-23", sec.schedule.path("releaseMin").asText());
        Session cap = Replayer.replay(e, "CR-020", "test");
        assertFalse(cap.schedule.path("emergency").asBoolean());
        assertTrue(cap.schedule.path("freezeMoved").asBoolean());
        assertEquals("2027-01-10", cap.schedule.path("releaseMax").asText());   // 12/21~1/4 동결 이후 첫 일요일
        assertTrue(cap.schedule.path("steps").toString().contains("서버 자원 준비"));
    }

    @Test
    public void 앱_CR_은_인프라_요인이_0점이고_일정만_더해진다() {
        Session s = Replayer.replay(TestSupport.engine(), "CR-001", "test");
        assertFalse(s.infra.path("isInfra").asBoolean());
        for (String f : new String[] {"SECURITY_SEVERITY", "SERVICE_DOWNTIME", "PROD_FOOTPRINT", "ROLLBACK_DIFFICULTY", "APP_COUPLING"}) {
            assertEquals(f, 0, factor(s, f));
        }
        assertEquals(11, s.risk.path("score").asInt());
        assertTrue(s.schedule.has("releaseMin"));
        assertFalse(s.effort.has("offHours"));
    }

    private static int factor(Session s, String id) {
        for (JsonNode f : s.risk.path("factors")) {
            if (id.equals(f.path("id").asText())) {
                return f.path("score").asInt();
            }
        }
        return -1;
    }
}
