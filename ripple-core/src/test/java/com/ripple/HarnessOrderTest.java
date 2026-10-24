package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import com.ripple.util.Json;
import org.junit.Test;

/** 상태머신 순서 강제. */
public class HarnessOrderTest {

    @Test
    public void 순서를_건너뛴_제출은_거부된다() {
        RippleEngine e = TestSupport.engine();
        JsonNode gold = Replayer.gold(e, "CR-003");
        Session s = e.start("CR-003", "test");
        assertEquals("INTENT", s.phase);
        SubmitResult r = e.submit(s.id, "TRACE", gold.get("trace"));
        assertFalse(r.accepted);
        assertTrue(r.errors.get(0).startsWith("[ORDER] 지금은 INTENT 단계"));
        assertEquals(1, e.get(s.id).totalRejections());
    }

    @Test
    public void 하네스_단계는_에이전트가_제출할_수_없다() {
        RippleEngine e = TestSupport.engine();
        Session s = e.start("CR-003", "test");
        for (String p : new String[]{"INTAKE", "ARTIFACT_MAP", "RISK", "EFFORT_BASIS", "COHERENCE", "REPORT"}) {
            SubmitResult r = e.submit(s.id, p, Json.obj());
            assertFalse(p, r.accepted);
            assertTrue(r.errors.get(0).contains("하네스 단계"));
        }
    }

    @Test
    public void 정상_진행이면_하네스_단계가_자동_실행되어_완료된다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-003", "test");
        assertTrue(s.isComplete());
        assertEquals(11, s.completedPhases.size() + 1); // INTAKE~REPORT 10단계 + DONE
        assertTrue(e.report(s.id).contains("## 5. 위험도"));
        assertEquals(e.spec.specHash, s.specHash);
    }

    @Test
    public void 저장된_세션은_재시작한_엔진에서도_이어서_진행된다() throws Exception {
        RippleEngine e = TestSupport.engine();
        JsonNode gold = Replayer.gold(e, "CR-003");
        Session s = e.start("CR-003", "test");
        assertTrue(e.submit(s.id, "INTENT", gold.get("intent")).accepted);
        RippleEngine restarted = new RippleEngine(e.spec, e.workDir,
                java.time.Clock.fixed(java.time.Instant.parse("2026-10-25T00:00:00Z"), java.time.ZoneId.of("Asia/Seoul")));
        Session loaded = restarted.get(s.id);
        assertEquals("TRACE", loaded.phase);
        assertTrue(restarted.submit(s.id, "TRACE", gold.get("trace")).accepted);
        assertTrue(restarted.submit(s.id, "SCOPE", gold.get("scope")).accepted);
        assertTrue(restarted.submit(s.id, "IMPROVE", gold.get("improve")).accepted);
        assertTrue(restarted.get(s.id).isComplete());
    }
}
