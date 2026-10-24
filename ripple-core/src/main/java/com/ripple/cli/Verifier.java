package com.ripple.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.CrValidator;
import com.ripple.engine.Gates;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.SchemaValidator;
import com.ripple.engine.Session;
import com.ripple.engine.SubmitResult;
import com.ripple.graph.CodeGraph;
import com.ripple.graph.GraphQueries;
import com.ripple.spec.Spec;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/** `ripple verify` — 설정·양식·정답셋·그래프·하네스를 실제로 실행해 검증하고 지표를 출력한다. */
public final class Verifier {
    private final RippleEngine engine;
    private final PrintStream out;
    private final List<String> failures = new ArrayList<>();

    public Verifier(RippleEngine engine, PrintStream out) {
        this.engine = engine;
        this.out = out;
    }

    public boolean run() {
        Spec spec = engine.spec;
        List<String> crIds = crIds();

        h("1. 설정·색인");
        out.printf("spec: protocol %s / workflow %s / rules %s / template %s / 지문 %s%n", Yaml.str(spec.manifest, "protocolVersion"),
                Yaml.str(spec.workflow, "version"), Yaml.str(spec.riskRules, "version"), Yaml.str(spec.crTemplate, "version"), spec.specHash);
        List<String> mf = spec.verifyManifest();
        if (mf.isEmpty()) {
            out.println("스펙 매니페스트: 파일 " + Yaml.list(spec.manifest, "files").size() + "개 지문 일치");
        } else {
            mf.forEach(e -> out.println("  ✗ " + e));
            failures.add("스펙 매니페스트 불일치 " + mf.size() + "건");
        }
        CodeGraph g = engine.graph();
        out.printf("소스 파일 %d개 (Java %d, 기타 %d), %s%n", g.classes.size() + g.otherFiles.size(), g.classes.size(),
                g.otherFiles.size(), engine.index().summary());
        out.println("단계 " + spec.phaseIds().size() + "개 " + spec.phaseIds());
        out.println("도구(ready) " + Yaml.list(spec.tools, "tools").size() + "개");

        h("2. CR 양식 검증");
        CrValidator cv = engine.crValidator();
        int crErr = 0;
        for (String id : crIds) {
            List<String> e = cv.validate(cv.load(id));
            crErr += e.size();
            e.forEach(x -> out.println("  " + id + " " + x));
        }
        out.println("CR " + crIds.size() + "건 검증, 오류 " + crErr + "건");
        if (crErr > 0) {
            failures.add("CR 양식 오류 " + crErr + "건");
        }
        int bad = cv.validate(badCr()).size();
        out.println("불량 CR 샘플 차단: 오류 " + bad + "건 검출 " + (bad >= 5 ? "(정상)" : "(이상)"));
        if (bad < 5) {
            failures.add("불량 CR 샘플을 충분히 잡지 못함");
        }

        h("3. xlsx 양식 왕복");
        int mismatch = 0;
        for (String id : crIds) {
            Path xlsx = spec.crPath("cases").resolve(id + ".xlsx");
            if (!Files.exists(xlsx)) {
                continue;
            }
            JsonNode a = cv.fromXlsx(xlsx);
            JsonNode b = Json.read(spec.crPath("cases").resolve(id + ".json"));
            for (Object f : Yaml.list(spec.crTemplate, "fields")) {
                String k = Yaml.str(f, "key");
                if (!String.valueOf(Json.text(a, k) == null ? "" : Json.text(a, k)).equals(Json.text(b, k) == null ? "" : Json.text(b, k))) {
                    mismatch++;
                    out.println("  " + id + " 필드 불일치: " + k);
                }
            }
        }
        out.println("CR " + crIds.size() + "건 xlsx ↔ json 필드 불일치 " + mismatch + "건");
        if (mismatch > 0) {
            failures.add("xlsx 왕복 불일치 " + mismatch + "건");
        }

        h("4. 정답셋 무결성");
        int goldErr = 0;
        SchemaValidator sv = new SchemaValidator(spec);
        Gates gates = engine.gates();
        for (String id : crIds) {
            JsonNode gold = Replayer.gold(engine, id);
            List<String> errs = new ArrayList<>();
            for (String p : Replayer.AGENT_PHASES) {
                errs.addAll(sv.validate(p, gold.get(p.toLowerCase())));
            }
            Session blank = new Session();
            errs.addAll(gates.check("TRACE", gold.get("trace"), blank));
            errs.addAll(gates.check("SCOPE", gold.get("scope"), blank));
            for (String t : Json.strings(gold.path("expected"), "modifyTargets")) {
                String kind = Map.of("sources", "SOURCE", "sql", "SQL", "screens", "SCREEN", "tables", "TABLE", "codes", "CODE")
                        .get(t.substring(0, t.indexOf(':')));
                if (!gates.exists(kind, t.substring(t.indexOf(':') + 1))) {
                    errs.add("정답 수정대상이 없음: " + t);
                }
            }
            errs.forEach(e -> out.println("  " + id + " " + e));
            goldErr += errs.size();
        }
        out.println("정답셋 " + crIds.size() + "건, 무결성 오류 " + goldErr + "건");
        if (goldErr > 0) {
            failures.add("정답셋 무결성 오류 " + goldErr + "건");
        }

        // 재생은 한 번만 하고 5·6 절에서 함께 쓴다
        Map<String, Session> replays = new LinkedHashMap<>();
        for (String id : crIds) {
            try {
                replays.put(id, Replayer.replay(engine, id, "replay"));
            } catch (RuntimeException e) {
                out.println("  ✗ " + e.getMessage());
                failures.add(id + " 재생 실패");
            }
        }

        h("5. 위험도 규칙 vs 정답셋(사람 판정)");
        int match = 0;
        for (Map.Entry<String, Session> e : replays.entrySet()) {
            Session s = e.getValue();
            String gold = s.accuracy.path("goldRisk").asText();
            boolean ok = s.accuracy.path("riskMatch").asBoolean();
            match += ok ? 1 : 0;
            out.printf("  %s  규칙=%-6s(%2d점)  사람=%-6s %s%n", e.getKey(), s.risk.path("level").asText(), s.risk.path("score").asInt(),
                    gold, ok ? "일치" : "불일치 ← 보정 검토");
        }
        out.printf("위험도 판정 일치율: %d/%d (%d%%)%n", match, replays.size(), replays.isEmpty() ? 0 : Math.round(match * 100.0 / replays.size()));

        h("5-2. 정적 분석 그래프");
        out.println(g.stats());
        out.println("  · 그래프 빌드 " + g.buildMillis + "ms");
        g.valueSets.forEach(v -> out.println("  · 값 집합 " + v.describe() + " " + v.values));

        h("5-3. 영향 후보 품질 (INTENT 키워드 가정치 기준)");
        candidateQuality(crIds);

        h("6. 정답셋 재생 (하네스 전 단계 + 산출물 매핑 정확도)");
        int tp = 0;
        int fp = 0;
        int fn = 0;
        for (Map.Entry<String, Session> e : replays.entrySet()) {
            Session s = e.getValue();
            JsonNode a = s.accuracy;
            tp += a.path("artifactTp").asInt();
            fp += a.path("artifactFp").asInt();
            fn += a.path("artifactFn").asInt();
            out.printf("  %s  영향범위 재현율=%.2f  범위판정=%s  위험도=%s  참고소요=%s~%s MD  산출물 TP/FP/FN=%d/%d/%d  경고 %d  → %s%n",
                    e.getKey(), a.path("impactRecall").asDouble(), a.path("scopeMatch").asBoolean() ? "일치" : "불일치",
                    s.risk.path("level").asText(), s.effort.path("min").asText(), s.effort.path("max").asText(),
                    a.path("artifactTp").asInt(), a.path("artifactFp").asInt(), a.path("artifactFn").asInt(),
                    s.coherence.path("warnings").size(), s.reportPath);
            if (!a.path("scopeMatch").asBoolean()) {
                failures.add(e.getKey() + " 범위 판정 불일치(재생)");
            }
        }
        out.printf("산출물 매핑(rule-v1) 정밀도 %.2f / 재현율 %.2f%n", tp + fp == 0 ? 0 : tp * 1.0 / (tp + fp), tp + fn == 0 ? 0 : tp * 1.0 / (tp + fn));

        h("7. 하네스 게이트 시험 (CR-001)");
        gateScenarios();

        h("결과");
        if (failures.isEmpty()) {
            out.println("검증 통과");
            return true;
        }
        out.println("검증 실패");
        failures.forEach(f -> out.println("  - " + f));
        return false;
    }

    private void candidateQuality(List<String> crIds) {
        Path evalFile = engine.spec.crPath("eval");
        JsonNode eval = Files.exists(evalFile) ? Json.read(evalFile).path("cases") : Json.obj();
        int goldTotal = 0;
        int inCand = 0;
        int enforcedHit = 0;
        int enforcedTotal = 0;
        for (String id : crIds) {
            JsonNode gold = Replayer.gold(engine, id);
            JsonNode intent = eval.has(id) ? eval.get(id) : gold.get("intent");
            List<GraphQueries.Candidate> cands = engine.queries().candidates(RippleEngine.intentInput(intent));
            Set<String> keys = new HashSet<>();
            Set<String> enforced = new HashSet<>();
            for (GraphQueries.Candidate c : cands) {
                keys.add(c.key);
                if (c.enforced) {
                    enforced.add(c.key);
                }
            }
            Set<String> goldKeys = new TreeSet<>(Json.strings(gold.path("expected"), "modifyTargets"));
            Set<String> excluded = new HashSet<>();
            gold.path("trace").path("excluded").forEach(x -> excluded.add(x.path("target").asText()));
            int in = 0;
            int enf = 0;
            List<String> missed = new ArrayList<>();
            for (String k : goldKeys) {
                if (keys.contains(k)) {
                    in++;
                } else {
                    missed.add(k);
                }
                if (enforced.contains(k)) {
                    enf++;
                }
            }
            int enfFp = 0;
            for (String k : enforced) {
                if (!goldKeys.contains(k) && !excluded.contains(k) && !excluded.contains(k.substring(k.indexOf(':') + 1))) {
                    enfFp++;
                }
            }
            goldTotal += goldKeys.size();
            inCand += in;
            enforcedHit += enf;
            enforcedTotal += enforced.size();
            out.printf("  %s  후보 %2d개(필수 %2d)  정답 수정대상 %2d개 중 후보 포함 %2d · 필수 포함 %2d  필수 오탐 %d%s%n", id, cands.size(),
                    enforced.size(), goldKeys.size(), in, enf, enfFp, missed.isEmpty() ? "" : "  누락: " + missed);
        }
        out.printf("그래프 후보 재현율 %.2f (%d/%d) · 필수 후보가 바로 잡은 비율 %.2f · 필수 후보 정밀도 %.2f (%d/%d)%n",
                goldTotal == 0 ? 0 : inCand * 1.0 / goldTotal, inCand, goldTotal, goldTotal == 0 ? 0 : enforcedHit * 1.0 / goldTotal,
                enforcedTotal == 0 ? 1.0 : enforcedHit * 1.0 / enforcedTotal, enforcedHit, enforcedTotal);
    }

    private void gateScenarios() {
        JsonNode gold = Replayer.gold(engine, "CR-001");
        Session s = engine.start("CR-001", "verify");
        expect("INTENT 전에 TRACE 제출", engine.submit(s.id, "TRACE", gold.get("trace")), "[ORDER]");
        expect("하네스 단계(RISK) 제출", engine.submit(s.id, "RISK", Json.obj()), "[ORDER]");
        ObjectNode badIntent = gold.get("intent").deepCopy();
        badIntent.set("changeTypes", Json.arr().add("PERIOD_CHANGE"));
        expect("허용 외 변경유형", engine.submit(s.id, "INTENT", badIntent), "[SCHEMA]");
        accept(engine.submit(s.id, "INTENT", gold.get("intent")));
        ObjectNode partial = Json.obj();
        ArrayNode two = partial.putArray("impacts");
        two.add(gold.get("trace").get("impacts").get(0));
        ObjectNode wrongLine = gold.get("trace").get("impacts").get(2).deepCopy();
        wrongLine.put("evidence", wrongLine.path("target").asText() + ":999");
        two.add(wrongLine);
        SubmitResult r = engine.submit(s.id, "TRACE", partial);
        long coverage = r.errors.stream().filter(e -> e.startsWith("[CANDIDATE_COVERAGE]")).count();
        long lineErr = r.errors.stream().filter(e -> e.startsWith("[EVIDENCE_VALID]")).count();
        out.printf("  필수 후보 2건만 제출 + 없는 줄(999) → %s: 줄 번호 오류 %d + 누락 의심 %d%n", r.accepted ? "통과(이상)" : "거부", lineErr, coverage);
        if (r.accepted || coverage == 0 || lineErr == 0) {
            failures.add("TRACE 게이트가 누락·줄 번호 오류를 잡지 못함");
        }
        ObjectNode withExcluded = gold.get("trace").deepCopy();
        ArrayNode imps = (ArrayNode) withExcluded.get("impacts");
        JsonNode removed = imps.remove(imps.size() - 1);
        ObjectNode ex = withExcluded.putArray("excluded").addObject();
        ex.put("target", Gates.key(removed));
        ex.put("reason", "공통코드는 운영팀이 관리 화면에서 직접 등록 (개발 범위 제외)");
        accept(engine.submit(s.id, "TRACE", withExcluded));
        out.println("  필수 후보 전부 + 1건 제외 사유 기재 → 통과 (다음 " + engine.get(s.id).phase + ")");
        ObjectNode badScope = gold.get("scope").deepCopy();
        ((ObjectNode) badScope.get("quotes").get(0)).put("text", "회원 등급은 브론즈, 실버, 골드, VIP 4단계로 운영한다.");
        expect("요구사항 원문과 다른 인용", engine.submit(s.id, "SCOPE", badScope), "[QUOTE_MATCH]");
        accept(engine.submit(s.id, "SCOPE", gold.get("scope")));
        accept(engine.submit(s.id, "IMPROVE", gold.get("improve")));
        Session done = engine.get(s.id);
        out.println("  정상 진행 → 완료, 거부 " + done.totalRejections() + "회 기록 " + done.rejections + " → " + done.reportPath);
    }

    private void expect(String name, SubmitResult r, String code) {
        boolean ok = !r.accepted && r.errors.stream().anyMatch(e -> e.startsWith(code));
        out.println("  " + name + " → " + (r.accepted ? "통과(이상)" : "거부: " + r.errors.get(0)));
        if (!ok) {
            failures.add("게이트 시험 실패: " + name);
        }
    }

    private void accept(SubmitResult r) {
        if (!r.accepted) {
            failures.add("정상 제출이 거부됨: " + r.errors);
        }
    }

    private static JsonNode badCr() {
        ObjectNode o = Json.obj();
        o.put("crId", "CR-1");
        o.put("title", "");
        o.put("requestDate", "2026/10/01");
        o.put("department", "");
        o.put("requester", "가상");
        o.put("content", "고쳐줘");
        o.put("desiredDate", "다음주");
        o.put("urgency", "긴급");
        return o;
    }

    private List<String> crIds() {
        try (Stream<Path> s = Files.list(engine.spec.crPath("cases"))) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.matches("CR-\\d{3}\\.json"))
                    .map(n -> n.replace(".json", "")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void h(String title) {
        out.println();
        out.println("== " + title + " ==");
    }

    public List<String> failures() {
        return failures;
    }
}
