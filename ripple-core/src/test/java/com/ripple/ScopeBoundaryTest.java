package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import com.ripple.util.Json;
import org.junit.Test;

/**
 * 신규/변경 경계 (SCOPE_BOUNDARY) — 판정이 세 질문의 답과 맞는지, 앞 단계 의도 해석과 어긋나지 않는지.
 * 실측에서 리플이 신규(NEW)를 변경(CHANGE)으로 본 6번이 모두 이 모순이었다 (의도 해석은 '새 외부 연계'·'신규 기능'인데 판정은 CHANGE).
 */
public class ScopeBoundaryTest {

    private static Session atScope(RippleEngine e, String cr) {
        Session s = e.start(cr, "test");
        assertTrue(e.submit(s.id, "INTENT", Replayer.gold(e, cr).get("intent")).accepted);
        assertTrue(e.submit(s.id, "TRACE", Replayer.gold(e, cr).get("trace")).accepted);
        return s;
    }

    /** 실측에서 AI 가 낸 모양 — 관련 요구사항을 인용하고 CHANGE, 새 동작은 적지 않음. */
    private static ObjectNode changeLikeAi(RippleEngine e, String rid) {
        ObjectNode p = Json.obj();
        p.put("decision", "CHANGE");
        ObjectNode b = p.putObject("boundary");
        b.put("withinBaseline", false);
        b.putNull("newCapability");
        ObjectNode rw = b.putObject("rewrite");
        String text = e.index().requirements.get(rid).text();
        rw.put("requirementId", rid);
        rw.put("before", text);
        rw.put("after", text.replace("한다", "하도록 바꾼다"));
        p.putArray("requirementIds").add(rid);
        p.putArray("quotes").addObject().put("requirementId", rid).put("text", text);
        p.put("rationale", "기준선 요구사항 내용 변경");
        return p;
    }

    @Test
    public void 새_외부_연계라고_해놓고_변경으로_판정하면_돌려보낸다() {
        RippleEngine e = TestSupport.engine();
        Session s = atScope(e, "CR-005");   // 의도 해석: EXTERNAL_INTEGRATION, 연계 대상 '카카오페이 결제 대행'
        SubmitResult r = e.submit(s.id, "SCOPE", changeLikeAi(e, "REQ-ORD-006"));
        assertFalse(r.accepted);
        assertTrue(r.errors.toString(), r.errors.stream().anyMatch(x -> x.startsWith("[SCOPE_BOUNDARY] 의도 해석에서 기존 연계에 없는 외부 연계")));
        assertTrue("기존 연계 대상을 알려 줌", r.errors.stream().anyMatch(x -> x.contains("결제대행사(PG)")));
    }

    @Test
    public void 신규_기능이라고_해놓고_변경으로_판정하면_돌려보낸다() {
        RippleEngine e = TestSupport.engine();
        Session s = atScope(e, "CR-007");   // 의도 해석: NEW_FEATURE
        SubmitResult r = e.submit(s.id, "SCOPE", changeLikeAi(e, "REQ-NTC-001"));
        assertFalse(r.accepted);
        assertTrue(r.errors.stream().anyMatch(x -> x.contains("'신규 기능(NEW_FEATURE)'")));
    }

    @Test
    public void 새_동작을_적어놓고_변경으로_판정하면_돌려보낸다() {
        RippleEngine e = TestSupport.engine();
        Session s = atScope(e, "CR-002");   // 의도 해석: SCREEN_CHANGE (신규 아님) — 답과 판정의 모순만 본다
        ObjectNode p = changeLikeAi(e, "REQ-MBR-001");
        ((ObjectNode) p.get("boundary")).put("newCapability", "목록을 엑셀로 내려받는 새 동작");
        SubmitResult r = e.submit(s.id, "SCOPE", p);
        assertFalse(r.accepted);
        assertTrue(r.errors.stream().anyMatch(x -> x.contains("관련 요구사항이 있어도, 그 요구사항이 정한 기능이 하지 않던") || x.contains("NEW 입니다")));
    }

    @Test
    public void 값만_바꾸는_요청은_변경으로_통과한다() {
        RippleEngine e = TestSupport.engine();
        Session s = atScope(e, "CR-001");   // VIP 등급 추가 — 등급 체계 문장의 항목만 바뀜
        assertTrue(e.submit(s.id, "SCOPE", Replayer.gold(e, "CR-001").get("scope")).accepted);
    }

    @Test
    public void 고쳐_쓴_문장은_기준선_원문에서_출발해야_한다() {
        RippleEngine e = TestSupport.engine();
        Session s = atScope(e, "CR-003");
        ObjectNode p = Replayer.gold(e, "CR-003").get("scope").deepCopy();
        ((ObjectNode) p.get("boundary").get("rewrite")).put("before", "주문 후 10일 이내에 취소할 수 있다.");
        SubmitResult r = e.submit(s.id, "SCOPE", p);
        assertFalse(r.accepted);
        assertTrue(r.errors.stream().anyMatch(x -> x.startsWith("[SCOPE_BOUNDARY] boundary.rewrite.before 는 REQ-ORD-004 원문 그대로")));
    }

    @Test
    public void 세_질문에_아무것도_답하지_않으면_돌려보낸다() {
        RippleEngine e = TestSupport.engine();
        Session s = atScope(e, "CR-003");
        ObjectNode p = Replayer.gold(e, "CR-003").get("scope").deepCopy();
        ((ObjectNode) p.get("boundary")).putNull("rewrite");
        SubmitResult r = e.submit(s.id, "SCOPE", p);
        assertFalse(r.accepted);
        assertTrue(r.errors.stream().anyMatch(x -> x.startsWith("[SCOPE_BOUNDARY] 세 질문 중 하나에는")));
    }

    @Test
    public void 사유를_적고_규칙과_다르게_판정하면_통과하되_담당자_확인_경고가_남는다() {
        RippleEngine e = TestSupport.engine();
        Session s = atScope(e, "CR-005");
        ObjectNode p = changeLikeAi(e, "REQ-ORD-006");
        ((ObjectNode) p.get("boundary")).put("override", "회의록에서 결제수단 추가는 기존 결제 기능의 변경으로 처리하기로 합의함");
        SubmitResult r = e.submit(s.id, "SCOPE", p);
        assertTrue(r.errors.toString(), r.accepted);
        SubmitResult done = e.submit(s.id, "IMPROVE", Replayer.gold(e, "CR-005").get("improve"));   // 정합성 점검은 IMPROVE 뒤에 돈다
        assertTrue(done.warnings.toString(), done.warnings.stream().anyMatch(w -> w.contains("신규/변경 경계 규칙과 다릅니다")));
        assertEquals("CHANGE", e.get(s.id).scope.path("decision").asText());
    }

    @Test
    public void 기존_연계_대상이면_새_연계로_보지_않는다() {
        RippleEngine e = TestSupport.engine();
        Session s = atScope(e, "CR-018");   // 결제대행사 승인 서버 IP 허용 — 연계 대상은 이미 있는 결제대행사(PG)
        assertTrue(e.submit(s.id, "SCOPE", Replayer.gold(e, "CR-018").get("scope")).accepted);
    }
}
