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
import com.ripple.harness.CandidateQuality;
import com.ripple.spec.Spec;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        // 정답셋(사람이 만든 정답)이 있는 요청만 정확도를 잰다 — 새 프로젝트에는 없는 것이 보통이다
        List<String> allCrs = crIds;
        List<String> goldCrs = crIds.stream().filter(id -> Files.exists(spec.crPath("gold").resolve(id + ".json"))).toList();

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
        out.println("운영 환경(인프라): " + (engine.infra().present() ? engine.infra().summary() : "없음"));
        out.println("단계 " + spec.phaseIds().size() + "개 " + spec.phaseIds());
        out.println("도구(ready) " + Yaml.list(spec.tools, "tools").size() + "개");

        h("1-2. 지식 문서 (RAG 색인)");
        com.ripple.knowledge.KnowledgeIndex kx = engine.knowledge();
        out.printf("지식 문서 %d건 → 색인 %d건 %s (approved 만, draft %d건 제외), 어휘 %d, 빌드 %dms%n", kx.all().size(),
                kx.indexed().size(), kx.countByType(), kx.all().size() - kx.indexed().size(), kx.vocabularySize(), kx.buildMillis);
        if (kx.errors().isEmpty()) {
            out.println("메타데이터 검사: 오류 0건 (knowledge-schema.yaml)");
        } else {
            kx.errors().forEach(e -> out.println("  ✗ " + e));
            failures.add("지식 문서 메타데이터 오류 " + kx.errors().size() + "건");
        }

        h("1-2b. 파일 수집 (sample-docs — PDF·워드·엑셀·파워포인트·한글·CSV, 읽기 어려운 경우 포함)");
        ingestSamples();

        h("1-3. 현장 문서 (연계·배치·타임시트·장애·보안 공지 무결성)");
        docIntegrity();

        h("2. CR 양식 검증");
        CrValidator cv = engine.crValidator();
        int crErr = 0;
        for (String id : allCrs) {
            List<String> e = cv.validate(cv.load(id));
            crErr += e.size();
            e.forEach(x -> out.println("  " + id + " " + x));
        }
        out.println("CR " + allCrs.size() + "건 검증, 오류 " + crErr + "건");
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
        for (String id : allCrs) {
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
        out.println("CR " + allCrs.size() + "건 xlsx ↔ json 필드 불일치 " + mismatch + "건");
        if (mismatch > 0) {
            failures.add("xlsx 왕복 불일치 " + mismatch + "건");
        }

        crIds = goldCrs;
        if (goldCrs.isEmpty()) {
            h("4~7. 정확도 (정답셋 비교)");
            out.println("정답셋이 없어 건너뜁니다 — 위험도 일치율·후보 재현율·산출물 매핑 정확도·게이트 시험은 사람이 만든 정답이 있어야 잽니다.");
            out.println("요청서는 " + spec.crPath("cases") + ", 그 정답은 " + spec.crPath("gold") + " 에 'CR-001.json' 꼴로 두면 다음부터 계산합니다 (없어도 분석은 됩니다).");
            h("5-2. 정적 분석 그래프");
            out.println(g.stats());
            out.println("  · 그래프 빌드 " + g.buildMillis + "ms");
            g.valueSets.forEach(v -> out.println("  · 값 집합 " + v.describe() + " " + v.values));
            if (g.classes.isEmpty()) {
                out.println("  ✗ 자바 소스를 하나도 읽지 못했습니다 — project.yaml 의 sourceRoot·javaRoot 를 확인하세요");
                failures.add("자바 소스 0개 — 소스 폴더 설정 확인");
            }
            return result();
        }
        if (goldCrs.size() < allCrs.size()) {
            List<String> none = new ArrayList<>(allCrs);
            none.removeAll(goldCrs);
            out.println();
            out.println("정답셋이 없는 요청 " + none.size() + "건은 정확도 계산에서 뺍니다: " + none);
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
                String kind = Map.of("sources", "SOURCE", "sql", "SQL", "screens", "SCREEN", "tables", "TABLE", "codes", "CODE",
                        "servers", "SERVER", "components", "COMPONENT", "network", "NETWORK").get(t.substring(0, t.indexOf(':')));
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

        h("6-2. 유사 과거 CR (RAG · 근거 수준 PRECEDENT)");
        precedents(replays);

        h("6-3. 현장 문서 연결 (연계·배치·과거 장애·취약점 공지)");
        int withIf = 0;
        int withInc = 0;
        int affected = 0;
        for (Map.Entry<String, Session> e : replays.entrySet()) {
            JsonNode c = e.getValue().context;
            if (c == null) {
                continue;
            }
            List<String> ifs = new ArrayList<>();
            c.path("interfaces").forEach(x -> ifs.add(x.path("id").asText()));
            List<String> bats = new ArrayList<>();
            c.path("batches").forEach(x -> bats.add(x.path("id").asText()));
            List<String> adv = new ArrayList<>();
            c.path("advisories").forEach(x -> adv.add(x.path("docId").asText(x.path("cve").asText()) + "=" + x.path("verdict").asText()));
            withIf += ifs.isEmpty() && bats.isEmpty() ? 0 : 1;
            withInc += c.path("incidents").size() > 0 ? 1 : 0;
            affected += (int) c.path("advisories").findValuesAsText("verdict").stream().filter("AFFECTED"::equals).count();
            if (!ifs.isEmpty() || !bats.isEmpty() || c.path("incidents").size() > 0 || !adv.isEmpty()) {
                out.printf("  %s  연계 %s 배치 %s · 과거 장애 %d건 · 공지 %s%n", e.getKey(), ifs, bats, c.path("incidentTotal").asInt(), adv);
            }
        }
        out.printf("연계·배치 영향 %d/%d CR · 과거 장애 연결 %d/%d CR · 취약점 공지 '해당' %d건%n", withIf, replays.size(), withInc, replays.size(), affected);

        h("7. 하네스 게이트 시험 (CR-001)");
        // 이 시험은 샘플 프로젝트의 CR-001 정답과 계약 문서(CON-MAINT-2025)에 맞춰 쓴 것이다
        if (goldCrs.contains("CR-001") && engine.knowledge().all().stream().anyMatch(d -> "CON-MAINT-2025".equals(d.id))) {
            gateScenarios();
        } else {
            out.println("샘플 프로젝트 전용 시험이라 건너뜁니다 (게이트 자체는 모든 분석에서 그대로 동작합니다)");
        }

        return result();
    }

    private boolean result() {
        h("결과");
        if (failures.isEmpty()) {
            out.println("검증 통과");
            return true;
        }
        out.println("검증 실패");
        failures.forEach(f -> out.println("  - " + f));
        return false;
    }

    /** 현장 문서끼리 맞는지 — 연계·배치가 가리키는 프로그램·방화벽·서버, 장애 이력의 대상, 타임시트 합계 = 과거 CR 실적. */
    private void docIntegrity() {
        com.ripple.index.ArtifactIndex ix = engine.index();
        com.ripple.infra.InfraIndex inf = engine.infra();
        java.util.Set<String> names = new java.util.HashSet<>();
        ix.programs.values().forEach(p -> names.add(p.name().replace(".xml", "")));
        List<String> errs = new ArrayList<>();
        for (var f : ix.interfaces.values()) {
            f.programs().forEach(pg -> {
                if (!names.contains(pg.replace(".xml", ""))) {
                    errs.add(f.id() + " 프로그램 없음: " + pg);
                }
            });
            f.firewalls().forEach(fw -> {
                if (!inf.network.containsKey(fw)) {
                    errs.add(f.id() + " 방화벽 정책 없음: " + fw);
                }
            });
        }
        for (var b : ix.batches.values()) {
            if (!inf.servers.containsKey(b.server())) {
                errs.add(b.id() + " 실행 서버 없음: " + b.server());
            }
            b.programs().forEach(pg -> {
                if (!names.contains(pg.replace(".xml", ""))) {
                    errs.add(b.id() + " 프로그램 없음: " + pg);
                }
            });
        }
        int incidents = 0;
        int security = 0;
        Map<String, Double> sheet = new LinkedHashMap<>();
        ix.timesheet.forEach(r -> sheet.merge(r.crId(), r.md(), Double::sum));
        int pastChecked = 0;
        for (com.ripple.knowledge.KnowledgeDoc d : engine.knowledge().indexed()) {
            if ("incident".equals(d.type)) {
                incidents++;
                d.strings("programs").forEach(pg -> {
                    if (!names.contains(pg)) {
                        errs.add(d.id + " 프로그램 없음: " + pg);
                    }
                });
                d.strings("screens").forEach(sc -> {
                    if (!ix.screens.containsKey(sc)) {
                        errs.add(d.id + " 화면 없음: " + sc);
                    }
                });
                d.strings("components").forEach(c -> {
                    if (!inf.components.containsKey(c)) {
                        errs.add(d.id + " 구성요소 없음: " + c);
                    }
                });
                d.strings("interfaces").forEach(c -> {
                    if (!ix.interfaces.containsKey(c)) {
                        errs.add(d.id + " 인터페이스 없음: " + c);
                    }
                });
                d.strings("batches").forEach(c -> {
                    if (!ix.batches.containsKey(c)) {
                        errs.add(d.id + " 배치 없음: " + c);
                    }
                });
            }
            if ("security".equals(d.type)) {
                security++;
                Object c = d.meta.get("component");
                if (c != null && !inf.components.containsKey(String.valueOf(c))) {
                    errs.add(d.id + " 구성요소 없음: " + c);
                }
            }
            if ("past-cr".equals(d.type) && d.number("actualMd") != null && !sheet.isEmpty()) {
                pastChecked++;
                double got = sheet.getOrDefault(d.id, 0.0);
                if (Math.abs(got - d.number("actualMd")) > 0.05) {
                    errs.add(d.id + " 타임시트 합계 " + got + " ≠ 실적 " + d.number("actualMd"));
                }
            }
        }
        out.printf("인터페이스 %d · 배치 %d · 장애 이력 %d · 보안 문서 %d · 타임시트 %d행 (과거 CR %d건 합계 대조)%n", ix.interfaces.size(),
                ix.batches.size(), incidents, security, ix.timesheet.size(), pastChecked);
        if (errs.isEmpty()) {
            out.println("문서 간 참조 오류 0건");
        } else {
            errs.forEach(e -> out.println("  ✗ " + e));
            failures.add("현장 문서 참조 오류 " + errs.size() + "건");
        }
    }

    private void candidateQuality(List<String> crIds) {
        CandidateQuality.Result r = CandidateQuality.compute(engine, crIds);
        for (CandidateQuality.Row x : r.rows()) {
            out.printf("  %s  후보 %2d개(필수 %2d)  정답 수정대상 %2d개 중 후보 포함 %2d · 필수 포함 %2d  필수 오탐 %d%s%n", x.crId(),
                    x.candidates(), x.enforced(), x.goldTargets(), x.inCandidates(), x.enforcedHit(), x.enforcedFalse(),
                    x.missed().isEmpty() ? "" : "  누락: " + x.missed());
        }
        out.printf("그래프 후보 재현율 %.2f (%d/%d) · 필수 후보가 바로 잡은 비율 %.2f · 필수 후보 정밀도 %.2f (%d/%d)%n",
                r.recall(), r.inCandidates(), r.goldTotal(), r.enforcedCatchRatio(), r.enforcedPrecision(), r.enforcedHit(),
                r.enforcedTotal());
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
        ObjectNode badRef = gold.get("scope").deepCopy();
        ObjectNode ref = badRef.putArray("knowledgeRefs").addObject();
        ref.put("docId", "CON-MAINT-2025");
        ref.put("evidence", "knowledge/contracts/CON-MAINT-2025.md:17");
        ref.put("quote", "기준선을 바꾸는 요청도 무상으로 처리한다");
        expect("계약 조항을 바꿔 쓴 지식 인용", engine.submit(s.id, "SCOPE", badRef), "[KNOWLEDGE_QUOTE]");
        accept(engine.submit(s.id, "SCOPE", gold.get("scope")));
        accept(engine.submit(s.id, "IMPROVE", gold.get("improve")));
        Session done = engine.get(s.id);
        out.println("  정상 진행 → 완료, 거부 " + done.totalRejections() + "회 기록 " + done.rejections + " → " + done.reportPath);
    }

    /** 유사 CR 검색 적중률(정답셋 가정치) + 실적 중앙값이 참고 범위 안에 드는지. */
    private void precedents(Map<String, Session> replays) {
        java.nio.file.Path f = engine.spec.crPath("eval").resolveSibling("similar-crs.json");
        JsonNode answers = java.nio.file.Files.exists(f) ? Json.read(f).path("answers") : Json.obj();
        int judged = 0;
        int hit1 = 0;
        int hit3 = 0;
        int found = 0;
        int within = 0;
        int warned = 0;
        for (Map.Entry<String, Session> e : replays.entrySet()) {
            Session s = e.getValue();
            List<String> ok = Json.strings(answers, e.getKey());
            var top = engine.knowledge().similarCrs(com.ripple.harness.PrecedentFinder.query(s.cr, s.intent),
                    Json.strings(s.intent, "changeTypes"), 3);
            List<String> ids = top.stream().map(x -> x.doc().id).toList();
            boolean h1 = !ids.isEmpty() && ok.contains(ids.get(0));
            boolean h3 = ids.stream().anyMatch(ok::contains);
            if (!ok.isEmpty()) {
                judged++;
                hit1 += h1 ? 1 : 0;
                hit3 += h3 ? 1 : 0;
            }
            JsonNode p = s.effort.path("precedents");
            String gap = p.path("gap").asText();
            found += p.path("n").asInt() > 0 ? 1 : 0;
            within += "WITHIN".equals(gap) ? 1 : 0;
            warned += "BELOW".equals(gap) || "ABOVE".equals(gap) ? 1 : 0;
            out.printf("  %s  검색 1~3위 %s  %s  · 하네스 병기 %d건 %s%s%n", e.getKey(), ids, ok.isEmpty() ? "" : (h1 ? "1위 적중" : h3 ? "3위 내 적중" : "빗나감 ← " + ok),
                    p.path("n").asInt(), gap, p.has("median") ? String.format(" (실적 중앙 %.1f MD / 참고 %.2f~%.2f)", p.path("median").asDouble(),
                            s.effort.path("min").asDouble(), s.effort.path("max").asDouble()) : "");
        }
        out.printf("유사 CR 적중률(정답셋 가정치 %d건): 1위 %d/%d · 3위 내 %d/%d%n", judged, hit1, judged, hit3, judged);
        out.printf("하네스 실적 병기 %d/%d CR · 실적 중앙값이 참고 범위 수준 %d건 · 차이 경고(C9) %d건%n", found, replays.size(), within, warned);
        if (judged > 0 && hit3 * 1.0 / judged < 0.8) {
            failures.add("유사 CR 3위 내 적중률이 80% 미만: " + hit3 + "/" + judged);
        }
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

    /** 시연·시험용 문서를 읽기만 해 보고(저장 안 함) 기대한 상태와 맞는지. 파일 이름에 기대 상태가 드러나 있다. */
    private void ingestSamples() {
        Path dir = engine.spec.root.resolve("sample-docs");
        if (!Files.isDirectory(dir)) {
            out.println("sample-docs 폴더 없음 — 건너뜀 (리플 저장소에 딸린 시험용 문서를 읽어 보는 단계)");
            return;
        }
        java.util.Map<String, String> expect = java.util.Map.of("contract-open-locked.pdf", "ENCRYPTED", "contract-truncated.pdf", "WARN",
                "scanned.pdf", "NEEDS_OCR", "broken.hwp", "FAIL");
        int ok = 0, n = 0;
        try (var s = Files.list(dir)) {
            for (Path p : s.sorted().toList()) {
                String name = p.getFileName().toString();
                if (name.startsWith(".") || name.equalsIgnoreCase("README.md")) {
                    continue;
                }
                n++;
                com.ripple.ingest.Extracted e = com.ripple.ingest.DocParser.parse(name, Files.readAllBytes(p));
                String want = expect.getOrDefault(name, "OK");
                boolean match = e.status.name().equals(want);
                ok += match ? 1 : 0;
                out.printf("  %s %-30s %-5s %-20s 글자 %,6d · 깨짐 %.1f%% · 머리말·꼬리말 %d줄 뺌%s%n", match ? "✓" : "✗", name, e.format,
                        e.status.label, e.chars(), e.brokenRatio() * 100, e.removedCount, e.warnings.isEmpty() ? "" : " · 참고 " + e.warnings.size());
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        out.printf("기대한 읽기 결과와 일치 %d/%d%n", ok, n);
        if (ok != n) {
            failures.add("파일 수집 기대 상태 불일치 " + (n - ok) + "건");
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
