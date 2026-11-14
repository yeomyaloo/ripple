package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.harness.TradeoffPlanner;
import com.ripple.util.Json;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** 정액 계약 맞교환 — 미착수·비필수·다른 영역만, 낮은 우선순위부터, 같은 입력이면 같은 결과. */
public class TradeoffTest {

    private static JsonNode effort(double min, double max) {
        return Json.obj().put("min", min).put("max", max);
    }

    @Test
    public void 필수_진행중_완료_같은영역은_빼지_않고_필요한_공수를_덮는다() {
        RippleEngine e = TestSupport.engine();
        TradeoffPlanner p = new TradeoffPlanner(e.index());
        // 회원 등급 변경(REQ-MBR-004~006) 7 MD
        JsonNode t = p.plan("CHANGE", List.of("REQ-MBR-004", "REQ-MBR-005", "REQ-MBR-006"), effort(4, 10), true, "CON-PHASE2-2026");
        assertTrue(t.path("applicable").asBoolean());
        assertEquals(7.0, t.path("need").asDouble(), 0.001);
        assertTrue(t.path("covers").asBoolean());
        assertTrue(t.path("planMd").asDouble() >= 7.0);
        Set<String> plan = new HashSet<>();
        t.path("plan").forEach(x -> plan.add(x.path("id").asText()));
        // 빠지면 안 되는 것: 필수(P2-008·P2-009), 개발 중(P2-007), 같은 영역 회원(P2-005)
        for (String no : List.of("P2-005", "P2-007", "P2-008", "P2-009")) {
            assertFalse(no + " 는 빼면 안 됨", plan.contains(no));
        }
        // 담긴 기능은 모두 미착수·비필수
        t.path("plan").forEach(x -> {
            assertEquals("미착수", x.path("status").asText());
            assertFalse("필수".equals(x.path("priority").asText()));
        });
        // 낮은 우선순위부터 — 계획에 '보통' 이 있으면 '낮음' 후보는 이미 다 담겨 있거나 남아도 덮이는 경우뿐
        JsonNode again = p.plan("CHANGE", List.of("REQ-MBR-004", "REQ-MBR-005", "REQ-MBR-006"), effort(4, 10), true, "CON-PHASE2-2026");
        assertEquals("같은 입력이면 같은 결과", t.toString(), again.toString());
    }

    @Test
    public void 정액_사업_시나리오는_필수를_지키고_뺀_기능을_다시_쓰지_않으며_다시_돌려도_같다() {
        java.nio.file.Path dir = TestSupport.root().resolve("scenarios/public-fixed");
        JsonNode r = new com.ripple.harness.ScenarioRunner().run(dir);
        JsonNode sum = r.path("summary");
        assertEquals(0, sum.path("mustCut").asInt());
        assertEquals(0, sum.path("uncovered").asInt());
        Set<String> seen = new HashSet<>();
        for (JsonNode st : r.path("steps")) {
            for (JsonNode x : st.path("result").path("plan")) {
                assertTrue("앞 요청에서 뺀 기능을 다시 뺌: " + x.path("id").asText(), seen.add(x.path("id").asText()));
                assertEquals("미착수", x.path("status").asText());
            }
        }
        assertEquals(24000000L, r.path("public").path("amountThousandWon").asLong());
        assertEquals("다시 돌려도 같은 결과", r.toString(), new com.ripple.harness.ScenarioRunner().run(dir).toString());
    }

    @Test
    public void 범위_내_요청이면_맞교환이_필요없다() {
        TradeoffPlanner p = new TradeoffPlanner(TestSupport.engine().index());
        JsonNode t = p.plan("IN_SCOPE", List.of("REQ-NTC-001"), effort(1, 2), true, "CON-PHASE2-2026");
        assertFalse(t.path("applicable").asBoolean());
    }

    @Test
    public void 빼도_모자라면_모자란_공수를_알려준다() {
        TradeoffPlanner p = new TradeoffPlanner(TestSupport.engine().index());
        JsonNode t = p.plan("NEW", List.of(), effort(80, 120), true, "CON-PHASE2-2026");
        assertFalse(t.path("covers").asBoolean());
        assertTrue(t.path("shortfall").asDouble() > 0);
        assertTrue(t.path("headline").asText().contains("모자람"));
    }

    @Test
    public void 인프라_변경은_대상이_아니고_유상_계약_고객_보고서에는_나가지_않는다() {
        RippleEngine e = TestSupport.engine();
        Session infra = Replayer.replay(e, "CR-019", "test");   // MySQL 업그레이드
        assertFalse(infra.effort.path("tradeoff").path("applicable").asBoolean());
        String before = System.getProperty("ripple.contract");
        System.setProperty("ripple.contract", "CHANGE_ORDER");   // 유지보수만 하는 유상 협의 계약
        try {
            Session s = Replayer.replay(e, "CR-001", "test");
            JsonNode report = new com.ripple.harness.ClientReport(e.spec, e.index()).build(s, false);
            assertTrue("유상 협의 계약의 고객 보고서에 삭감 후보가 없어야 함", report.path("tradeoff").isMissingNode());
            assertTrue(report.path("scope").path("label").asText().contains("유상"));
        } finally {
            if (before == null) {
                System.clearProperty("ripple.contract");
            } else {
                System.setProperty("ripple.contract", before);
            }
        }
    }

    @Test
    public void 분석이_끝나면_공수_결과에_맞교환안이_붙는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        JsonNode t = s.effort.path("tradeoff");
        assertTrue(t.path("applicable").asBoolean());
        assertTrue("기본 계약 방식은 정액", t.path("primary").asBoolean());
        assertTrue(t.path("plan").size() > 0);
        JsonNode report = new com.ripple.harness.ClientReport(e.spec, e.index()).build(s, false);
        assertTrue("정액이면 고객 보고서에 범위 조정안", report.path("tradeoff").path("plan").size() > 0);
        assertTrue(report.path("scope").path("label").asText().contains("범위 조정"));
    }

    // ── 선행 관계 (tradeoff-v2)
    private static com.ripple.index.ArtifactIndex.BacklogItem bi(String id, String cat, String prio, String status, double md, String... deps) {
        return new com.ripple.index.ArtifactIndex.BacklogItem(id, cat, id + " 기능", prio, status, md, List.of(), "", List.of(deps));
    }

    @Test
    public void 필수_기능이_기대는_선행_기능은_빼지_않는다() {
        // B(낮음·작음)는 빼기 좋은 후보지만, 필수 기능 A 가 B 를 쓴다
        var backlog = List.of(bi("A", "보안", "필수", "미착수", 10, "B"), bi("B", "보안로그", "낮음", "미착수", 5), bi("C", "통계", "보통", "미착수", 6));
        JsonNode t = new TradeoffPlanner(backlog, java.util.Map.of()).plan("NEW", List.of(), Set.of(), effort(4, 6), true, "가상");
        assertTrue(t.toString(), t.path("plan").findValuesAsText("id").equals(List.of("C")));
        JsonNode exB = null;
        for (JsonNode x : t.path("excluded")) {
            if ("B".equals(x.path("id").asText())) {
                exB = x;
            }
        }
        assertTrue(t.toString(), exB != null && exB.path("reason").asText().startsWith("선행 기능 — A"));
    }

    @Test
    public void 선행_기능을_빼면_기대는_기능도_함께_뺀다() {
        // P(낮음)를 빼면 P 에 기대는 Q 도 동작하지 않으므로 함께 빠진다
        var backlog = List.of(bi("P", "알림", "낮음", "미착수", 4), bi("Q", "포인트", "보통", "미착수", 3, "P"), bi("R", "통계", "보통", "미착수", 2));
        JsonNode t = new TradeoffPlanner(backlog, java.util.Map.of()).plan("NEW", List.of(), Set.of(), effort(3, 4), true, "가상");
        List<String> ids = t.path("plan").findValuesAsText("id");
        assertTrue(t.toString(), ids.contains("P") && ids.contains("Q"));
        boolean cascade = false;
        for (JsonNode x : t.path("plan")) {
            cascade |= "Q".equals(x.path("id").asText()) && x.path("cascade").asText().contains("선행 기능 P");
        }
        assertTrue("함께 뺀 이유가 남아야 함: " + t, cascade);
        // 덜 빼기에서도 선행 기능만 빠지고 기대는 기능이 남는 일은 없다
        assertFalse(ids.contains("Q") && !ids.contains("P"));
    }

    @Test
    public void 조정안은_제안이고_발주처_승인_단계가_붙는다() {
        TradeoffPlanner p = new TradeoffPlanner(TestSupport.engine().index());
        JsonNode t = p.plan("NEW", List.of(), effort(5, 7), true, "CON-PHASE2-2026");
        assertTrue(t.path("approvalRequired").asBoolean());
        assertEquals(4, t.path("approval").size());
        assertTrue(t.path("approval").get(1).asText().contains("발주처"));
        assertTrue(t.path("approval").get(3).asText().contains("과업 변경 확인서"));
    }

    @Test
    public void 시나리오에서_필수_기능이_쓰는_선행_기능은_끝까지_빠지지_않는다() {
        JsonNode r = new com.ripple.harness.ScenarioRunner().run(TestSupport.root().resolve("scenarios/public-fixed"));
        for (JsonNode c : r.path("summary").path("cut")) {
            assertFalse("F-18 은 필수 기능 F-17(이상 거래 탐지)의 선행 기능", "F-18".equals(c.path("id").asText()));
        }
    }
}
