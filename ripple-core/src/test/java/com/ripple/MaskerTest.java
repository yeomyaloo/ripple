package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.RippleEngine;
import com.ripple.knowledge.KnowledgeIndex;
import com.ripple.tools.RippleTools;
import com.ripple.util.Json;
import com.ripple.util.Masker;
import java.nio.file.Files;
import java.util.List;
import org.junit.Test;

/** 개인정보 가리기 — AI 에게 넘기는 도구 결과에서 주민번호·이메일·전화번호·지정한 이름을 가리고, 인용 검사는 그대로 통과하는지. */
public class MaskerTest {
    private static final Masker M = new Masker(true, List.of("가나다", "가나다공사"));

    @Test
    public void masksPatternsAndNames() {
        assertEquals("[주민번호] / [이메일] / [전화번호] / [전화번호] / [전화번호]",
                M.mask("900101-1234567 / hong.gd@abc.co.kr / 010-1234-5678 / 01012345678 / 02-123-4567"));
        assertEquals("긴 이름부터 가린다", "[가린 이름] 담당 [가린 이름]", M.mask("가나다공사 담당 가나다"));
    }

    @Test
    public void leavesOrdinaryNumbersAlone() {
        String s = "CR-001 2026-11-14 10:00 금액 24000000 REQ-012 1234567890123 v1.2.3 TB_MEMBER";
        assertEquals(s, M.mask(s));
    }

    @Test
    public void offMeansUnchanged() {
        String s = "hong@abc.com 010-1234-5678";
        assertEquals(s, new Masker(false, List.of("abc")).mask(s));
        assertEquals("기본 설정은 켜짐", "[이메일]", Masker.of(java.util.Map.of()).mask("hong@abc.com"));
    }

    @Test
    public void toolResultsSentToAiAreMasked() throws Exception {
        RippleEngine e = TestSupport.engine();
        assertTrue("project.yaml 의 privacy.mask 가 켜져 있다", e.spec.masker.enabled());
        String path = "src/main/resources/db/data.sql";
        String original = Files.readString(e.spec.sourceRoot().resolve(path));
        assertTrue(original.contains("010-0000-0001") && original.contains("user0001@example.com"));

        JsonNode r = new RippleTools(e, "chat").call("ripple_read_file", Json.obj().put("path", path).put("fromLine", 121).put("toLine", 125));
        String text = Json.compact(r);
        assertFalse("전화번호가 AI 에게 가지 않는다", text.contains("010-0000-0001"));
        assertFalse("이메일이 AI 에게 가지 않는다", text.contains("user0001@example.com"));
        assertTrue(text, text.contains("[전화번호]") && text.contains("[이메일]"));
        assertTrue("가린 개수를 알려 준다", r.path("masked").path("[전화번호]").asInt() >= 1);
        assertEquals("원본 파일은 그대로", original, Files.readString(e.spec.sourceRoot().resolve(path)));
    }

    @Test
    public void maskedQuotePassesQuoteCheck() {
        RippleEngine e = TestSupport.engine();
        KnowledgeIndex k = e.knowledge();
        for (KnowledgeIndex.Hit h : k.search("장애", null, 20)) {
            String q = h.quote();
            String word = q.replaceAll("[^가-힣]", " ").trim().split("\\s+")[0];
            if (word.length() < 2 || q.replace(word, "").strip().length() < 5) {
                continue;
            }
            Masker m = new Masker(true, List.of(word));
            String masked = m.mask(q);
            assertNotNull("가린 인용은 원문 비교만으로는 다르다", k.quoteError(h.doc().id, h.evidence(), masked));
            assertNull("AI 가 받은 가린 원문 그대로면 통과", k.quoteError(h.doc().id, h.evidence(), masked, m::mask));
            assertNull("원문 그대로도 통과", k.quoteError(h.doc().id, h.evidence(), q, m::mask));
            return;
        }
        throw new AssertionError("시험할 지식 문서 인용을 찾지 못함");
    }
}
