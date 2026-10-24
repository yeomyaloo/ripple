package com.ripple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.cli.Replayer;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.graph.CodeGraph;
import com.ripple.graph.GraphQueries;
import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.Test;

/** 결정론, 그래프·필수 후보, 정합성, 스펙 지문, CR 양식. */
public class AnalysisTest {

    @Test
    public void 같은_입력이면_분석서가_같다() {
        Session a = Replayer.replay(TestSupport.engine(), "CR-001", "test");
        Session b = Replayer.replay(TestSupport.engine(), "CR-001", "test");
        assertEquals(Json.compact(a.risk), Json.compact(b.risk));
        assertEquals(Json.compact(a.effort), Json.compact(b.effort));
        assertEquals(Json.compact(a.artifacts), Json.compact(b.artifacts));
        String ra = strip(Files2.read(TestSupport.root().resolve(a.reportPath).normalize().toAbsolutePath()));
        String rb = strip(Files2.read(TestSupport.root().resolve(b.reportPath).normalize().toAbsolutePath()));
        assertEquals(ra, rb);
    }

    private static String strip(String md) {
        return md.lines().filter(l -> !l.contains("세션") && !l.contains("저널")).collect(Collectors.joining("\n"));
    }

    @Test
    public void 값_집합은_enum_CHECK_공통코드를_하나로_묶고_필수_후보는_정답과_같다() {
        RippleEngine e = TestSupport.engine();
        CodeGraph g = e.graph();
        CodeGraph.ValueSet grade = g.valueSet("MemberGrade");
        assertEquals("MemberGrade = CK_MEMBER_GRADE = MEMBER_GRADE", grade.describe());
        assertEquals("DeliveryStatus", g.valueSet("CK_DELIVERY_STATUS").enumClass);
        JsonNode gold = Replayer.gold(e, "CR-001");
        Set<String> enforced = e.queries().candidates(RippleEngine.intentInput(gold.get("intent"))).stream()
                .filter(c -> c.enforced).map(c -> c.key).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(new TreeSet<>(Json.strings(gold.get("expected"), "modifyTargets")), enforced);
    }

    @Test
    public void 정책값_중복_하드코딩을_찾는다() {
        RippleEngine e = TestSupport.engine();
        List<GraphQueries.Candidate> c = e.queries().candidates(new GraphQueries.IntentInput(
                List.of("POLICY_VALUE_CHANGE"), List.of("무료배송"), null, "FREE_SHIPPING_AMOUNT"));
        Set<String> enforced = c.stream().filter(x -> x.enforced).map(x -> x.key).collect(Collectors.toSet());
        assertTrue(enforced.contains("screens:SCR-PRD-001"));
        assertTrue(enforced.contains("sources:src/main/resources/templates/fragments/layout.html"));
        assertEquals(5, enforced.size());
    }

    @Test
    public void 정합성_점검은_신규인데_신규_구성요소가_없으면_경고한다() {
        Session s = Replayer.replay(TestSupport.engine(), "CR-007", "test");
        assertTrue(s.coherence.path("warnings").toString().contains("C3"));
        Session ok = Replayer.replay(TestSupport.engine(), "CR-003", "test");
        assertEquals(0, ok.coherence.path("warnings").size());
    }

    @Test
    public void 스펙_지문은_파일이_바뀌면_달라진다() throws Exception {
        Spec spec = TestSupport.spec();
        assertTrue(spec.verifyManifest().toString(), spec.verifyManifest().isEmpty());
        Map<String, String> files = Spec.fileHashes(spec.specDir);
        String original = Spec.computeHash(files);
        files.put("workflow.yaml", "tampered");
        assertFalse(original.equals(Spec.computeHash(files)));
    }

    @Test
    public void CR_양식_검증과_xlsx_왕복() {
        RippleEngine e = TestSupport.engine();
        Path cases = e.spec.crPath("cases");
        JsonNode fromXlsx = e.crValidator().fromXlsx(cases.resolve("CR-001.xlsx"));
        JsonNode fromJson = Json.read(cases.resolve("CR-001.json"));
        assertEquals(Json.compact(fromJson), Json.compact(fromXlsx));
        assertTrue(e.crValidator().validate(fromJson).isEmpty());
        com.fasterxml.jackson.databind.node.ObjectNode bad = fromJson.deepCopy();
        bad.put("urgency", "긴급");
        bad.put("crId", "CR-1");
        assertEquals(2, e.crValidator().validate(bad).size());
        assertTrue(Files.exists(cases.resolve("CR-015.xlsx")));
    }
}
