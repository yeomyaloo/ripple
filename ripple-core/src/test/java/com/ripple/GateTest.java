package com.ripple;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import org.junit.Test;

/** 게이트: 필수 후보 누락, 근거 줄 번호, 원문 인용. */
public class GateTest {

    private static Session atTrace(RippleEngine e, String cr) {
        Session s = e.start(cr, "test");
        assertTrue(e.submit(s.id, "INTENT", Replayer.gold(e, cr).get("intent")).accepted);
        return s;
    }

    @Test
    public void 필수_후보를_빠뜨리면_누락_의심으로_거부된다() {
        RippleEngine e = TestSupport.engine();
        Session s = atTrace(e, "CR-001");
        ObjectNode trace = Replayer.gold(e, "CR-001").get("trace").deepCopy();
        ArrayNode impacts = (ArrayNode) trace.get("impacts");
        while (impacts.size() > 2) {
            impacts.remove(impacts.size() - 1);
        }
        SubmitResult r = e.submit(s.id, "TRACE", trace);
        assertFalse(r.accepted);
        assertTrue(r.errors.stream().anyMatch(x -> x.startsWith("[CANDIDATE_COVERAGE] 누락 의심: screens:SCR-MBR-001")));
        assertTrue(r.errors.stream().anyMatch(x -> x.contains("codes:MEMBER_GRADE")));
    }

    @Test
    public void 제외_사유를_적으면_통과한다() {
        RippleEngine e = TestSupport.engine();
        Session s = atTrace(e, "CR-001");
        ObjectNode trace = Replayer.gold(e, "CR-001").get("trace").deepCopy();
        ArrayNode impacts = (ArrayNode) trace.get("impacts");
        impacts.remove(impacts.size() - 1);
        ObjectNode ex = trace.putArray("excluded").addObject();
        ex.put("target", "MEMBER_GRADE");
        ex.put("reason", "운영팀이 관리 화면에서 직접 등록");
        assertTrue(e.submit(s.id, "TRACE", trace).accepted);
    }

    @Test
    public void 없는_줄을_근거로_들면_거부된다() {
        RippleEngine e = TestSupport.engine();
        Session s = atTrace(e, "CR-003");
        ObjectNode trace = Replayer.gold(e, "CR-003").get("trace").deepCopy();
        ((ObjectNode) trace.get("impacts").get(0)).put("evidence", "src/main/java/com/example/shop/order/OrderPolicy.java:999");
        ((ObjectNode) trace.get("impacts").get(1)).put("target", "src/main/java/com/example/shop/order/NoSuch.java");
        SubmitResult r = e.submit(s.id, "TRACE", trace);
        assertFalse(r.accepted);
        assertTrue(r.errors.stream().anyMatch(x -> x.startsWith("[EVIDENCE_VALID]") && x.contains("999")));
        assertTrue(r.errors.stream().anyMatch(x -> x.startsWith("[TARGET_EXISTS]")));
    }

    @Test
    public void 원문과_다른_인용은_거부된다() {
        RippleEngine e = TestSupport.engine();
        JsonNode gold = Replayer.gold(e, "CR-003");
        Session s = atTrace(e, "CR-003");
        assertTrue(e.submit(s.id, "TRACE", gold.get("trace")).accepted);
        ObjectNode scope = gold.get("scope").deepCopy();
        ((ObjectNode) scope.get("quotes").get(0)).put("text", "주문 후 3일 이내이며 배송이 시작되지 않은 주문은 취소할 수 있다.");
        SubmitResult r = e.submit(s.id, "SCOPE", scope);
        assertFalse(r.accepted);
        assertTrue(r.errors.get(0).startsWith("[QUOTE_MATCH]"));
    }
}
