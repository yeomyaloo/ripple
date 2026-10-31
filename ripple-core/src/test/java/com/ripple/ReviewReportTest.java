package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.harness.ClientReport;
import com.ripple.util.Json;
import com.ripple.util.Xlsx;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import org.junit.Test;

/** 담당자 검토·승인, 고객 보고서(KPI), 엑셀 출력(전체·탭별). */
public class ReviewReportTest {

    private static ObjectNode body(Object... kv) {
        ObjectNode o = Json.obj();
        for (int i = 0; i < kv.length; i += 2) {
            o.set((String) kv[i], Json.MAPPER.valueToTree(kv[i + 1]));
        }
        return o;
    }

    @Test
    public void 판정을_바꾸려면_사유가_필요하고_승인은_검토자가_필요하다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        expectError(() -> e.review(s.id, body("status", "APPROVED")), "검토자 이름");
        expectError(() -> e.review(s.id, body("status", "DRAFT", "riskLevel", "LOW")), "사유가 필요");
        expectError(() -> e.review(s.id, body("status", "DRAFT", "finalMd", -1)), "0보다 큰");
        Session r = e.review(s.id, body("status", "APPROVED", "reviewer", "가상검토자", "riskLevel", "MEDIUM", "riskReason", "과거 결함 이력 반영",
                "finalMd", 10, "unitPrices", Map.of("DEV", 500000, "QA", 400000, "PM", 600000)));
        assertEquals("APPROVED", r.review.path("status").asText());
        assertEquals(1, r.review.path("history").size());
        assertTrue(r.review.path("history").get(0).path("changes").asText().contains("위험도 HIGH→MEDIUM"));
        // 진행 중 세션은 검토 불가
        Session running = e.start("CR-002", "test");
        expectError(() -> e.review(running.id, body("status", "DRAFT")), "분석이 끝난");
    }

    @Test
    public void 고객_보고서는_사람이_확정한_값을_쓰고_내부_정보는_넣지_않는다() {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-001", "test");
        ClientReport cr = new ClientReport(e.spec, e.index());
        JsonNode draft = cr.build(s, false);
        assertEquals("DRAFT", draft.path("meta").path("status").asText());
        assertEquals("단가 입력 전", kpi(draft, "amount"));

        e.review(s.id, body("status", "APPROVED", "reviewer", "가상검토자", "finalMd", 10,
                "unitPrices", Map.of("DEV", 500000, "QA", 400000, "PM", 600000), "answers", Map.of("기존 GOLD 회원 중 대상자 일괄 승급 여부", "일괄 승급")));
        JsonNode r = cr.build(e.get(s.id), false);
        assertEquals("확정", r.path("meta").path("statusLabel").asText());
        assertEquals("10", kpi(r, "effort"));
        assertEquals("4,950,000", kpi(r, "amount"));
        assertEquals(8, r.path("kpis").size());
        String all = r.toString();
        for (String internal : List.of("rejection", "prompt", "accuracy", "하네스", "게이트")) {
            assertFalse("고객 보고서에 내부 정보: " + internal, all.contains(internal));
        }
        // 요약에는 근거(파일:줄)가 없고, 상세에는 있다
        assertFalse(r.path("impacts").get(0).path("items").get(0).has("evidence"));
        assertTrue(cr.build(e.get(s.id), true).path("impacts").get(0).path("items").get(0).has("evidence"));
    }

    @Test
    public void 엑셀은_전체와_탭별로_나오고_다시_읽힌다() throws Exception {
        RippleEngine e = TestSupport.engine();
        Session s = Replayer.replay(e, "CR-005", "test");
        ClientReport cr = new ClientReport(e.spec, e.index());
        ObjectNode r = cr.build(s, true);
        assertEquals(9, sheets(cr.xlsx(r)));   // 요약·영향 범위·무상유상·위험도·공수금액·작업 일정·고칠 문서·확인 요청·개선 제안
        assertEquals(2, sheets(cr.xlsx(r, "schedule")));
        assertEquals(2, sheets(cr.xlsx(r, "impact")));
        assertEquals(3, sheets(cr.xlsx(r, "risk")));   // 요약 + 위험도 + 공수·금액
        Path f = Files.createTempFile("ripple", ".xlsx");
        Files.write(f, cr.xlsx(r, "scope"));
        List<List<String>> rows = Xlsx.readFirstSheet(f);
        assertTrue(rows.get(0).get(0).startsWith("영향도 분석 보고서 — CR-005"));
    }

    private static int sheets(byte[] xlsx) throws Exception {
        Path f = Files.createTempFile("ripple", ".xlsx");
        Files.write(f, xlsx);
        try (ZipFile z = new ZipFile(f.toFile())) {
            return (int) z.stream().filter(x -> x.getName().startsWith("xl/worksheets/")).count();
        }
    }

    private static String kpi(JsonNode r, String key) {
        for (JsonNode k : r.path("kpis")) {
            if (key.equals(k.path("key").asText())) {
                return k.path("value").asText();
            }
        }
        return null;
    }

    private static void expectError(Runnable r, String contains) {
        try {
            r.run();
            fail("예외가 나야 함: " + contains);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            assertTrue(ex.getMessage(), ex.getMessage().contains(contains));
        }
    }
}
