package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.harness.ClientReport;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** 현장 문서 연결 — 인터페이스·배치, 과거 장애, 취약점 공지 대조, 절차, 타임시트 역할 비율, 공수 반영. */
public class DocsTest {

    @Test
    public void 결제_변경은_PG_연계와_결제_장애_이력을_붙인다() {
        Session s = Replayer.replay(TestSupport.engine(), "CR-005", "test");
        List<String> ifs = ids(s.context.path("interfaces"), "id");
        assertTrue(ifs.toString(), ifs.containsAll(List.of("IF-001", "IF-002")));
        assertTrue(s.context.path("interfaces").get(0).path("direct").asBoolean());
        assertTrue(ids(s.context.path("incidents"), "docId").contains("INC-2025-001"));
        JsonNode inc = s.context.path("incidents").get(0);
        assertTrue(inc.path("evidence").asText().startsWith("knowledge/incidents/"));
        assertTrue(s.effort.path("lines").toString().contains("연계 시험 IF-001"));
        assertTrue(s.coherence.path("warnings").toString().contains("C15"));
    }

    @Test
    public void 취약점_공지를_운영_설치_버전과_대조한다() {
        Session s = Replayer.replay(TestSupport.engine(), "CR-016", "test");
        JsonNode a = s.context.path("advisories").get(0);
        assertEquals("ADV-2026-031", a.path("docId").asText());
        assertEquals("10.1.20", a.path("installed").asText());
        assertEquals("AFFECTED", a.path("verdict").asText());
        assertTrue(ids(s.context.path("procedures"), "docId").contains("PRC-002"));
    }

    @Test
    public void 배치_서버_작업은_배치_목록을_모두_잡는다() {
        Session s = Replayer.replay(TestSupport.engine(), "CR-019", "test");
        assertEquals(List.of("BAT-001", "BAT-002", "BAT-003", "BAT-004"), ids(s.context.path("batches"), "id"));
        assertTrue(ids(s.context.path("procedures"), "docId").contains("PRC-003"));
    }

    @Test
    public void 유사_과거_CR_의_실제_역할_비율을_타임시트로_낸다() {
        Session s = Replayer.replay(TestSupport.engine(), "CR-001", "test");
        JsonNode split = s.effort.path("precedents").path("roleSplit");
        assertFalse(split.isMissingNode());
        assertTrue(split.path("shares").has("DEV"));
        assertTrue(s.effort.path("basis").toString().contains("타임시트"));
    }

    @Test
    public void 고객_보고서에_연계와_공지는_있고_장애_이력은_없다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-016", "test");
        JsonNode r = new ClientReport(e.spec, e.index()).build(s, false);
        assertNotNull(r.get("links"));
        assertEquals(1, r.path("links").path("advisories").size());
        assertFalse(r.toString().contains("INC-"));
    }

    private static List<String> ids(JsonNode arr, String key) {
        List<String> out = new ArrayList<>();
        arr.forEach(x -> out.add(x.path(key).asText()));
        return out;
    }
}
