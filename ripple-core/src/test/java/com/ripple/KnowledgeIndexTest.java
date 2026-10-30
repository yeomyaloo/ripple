package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ripple.knowledge.KnowledgeIndex;
import com.ripple.knowledge.Tokenizer;
import java.util.List;
import org.junit.Test;

/** 지식 검색(RAG) — 토큰화, approved 만 색인, 결정론, 근거 줄, 유사 과거 CR. */
public class KnowledgeIndexTest {

    @Test
    public void 한글은_2글자_단위_코드명은_조각까지_토큰화한다() {
        List<String> t = Tokenizer.tokens("골드 등급을 MemberGrade 에 FREE_SHIPPING_AMOUNT");
        assertTrue(t.containsAll(List.of("골드", "등급", "급을", "membergrade", "member", "grade",
                "free_shipping_amount", "free", "shipping", "amount")));
    }

    @Test
    public void 승인된_문서만_색인하고_메타데이터_오류가_없다() {
        KnowledgeIndex ix = TestSupport.engine().knowledge();
        assertTrue(ix.errors().toString(), ix.errors().isEmpty());
        assertEquals(ix.all().size() - 2, ix.indexed().size());
        assertTrue(ix.search("멤버십 유료 구독", "past-cr", 5).stream().noneMatch(h -> h.doc().id.equals("PCR-2025-041")));
        assertNull(ix.get("PCR-2025-041").number("actualMd"));
    }

    @Test
    public void 같은_질의는_같은_결과이고_근거_줄은_원문과_같다() {
        KnowledgeIndex a = TestSupport.engine().knowledge();
        KnowledgeIndex b = TestSupport.engine().knowledge();
        var x = a.search("무료배송 기준 안내 문구", null, 5);
        var y = b.search("무료배송 기준 안내 문구", null, 5);
        assertEquals(x.toString().replaceAll("KnowledgeDoc@\\w+", ""), y.toString().replaceAll("KnowledgeDoc@\\w+", ""));
        for (var h : x) {
            int line = Integer.parseInt(h.evidence().substring(h.evidence().lastIndexOf(':') + 1));
            assertTrue(h.doc().lines.get(line - 1).contains(h.quote()));
        }
    }

    @Test
    public void 일상어로_용어집과_과거_CR을_찾는다() {
        KnowledgeIndex ix = TestSupport.engine().knowledge();
        assertEquals("GLS-007", ix.search("얼마 이상 사면 배송비 면제", "glossary", 3).get(0).doc().id);
        assertEquals("GLS-004", ix.search("카카오페이 간편결제", "glossary", 3).get(0).doc().id);
        var vip = ix.similarCrs("VIP 등급 만들어 주세요 골드 위에 할인 적립", List.of("CODE_VALUE_ADD", "POLICY_VALUE_CHANGE"), 3);
        assertEquals("PCR-2025-001", vip.get(0).doc().id);
        var cancel = ix.similarCrs("주문 취소 기간을 2주로 늘려 주세요", List.of("POLICY_VALUE_CHANGE"), 3);
        assertEquals("PCR-2025-008", cancel.get(0).doc().id);
        assertFalse(cancel.get(0).doc().number("actualMd") == null);
    }
}
