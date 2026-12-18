package com.ripple.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.api.ApiOrchestrator;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.graph.GraphQueries;
import com.ripple.mcp.McpServer;
import com.ripple.spec.Spec;
import com.ripple.tools.RippleTools;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** Ripple CLI 진입점. */
public final class Main {
    public static final String VERSION = "0.6.16";

    private Main() {
    }

    /** 잘못 친 명령·없는 파일 같은 사용자 쪽 문제는 이유 한 줄만 보여 준다 (자바 오류 줄은 RIPPLE_DEBUG=1 일 때만). */
    public static void main(String[] argv) throws Exception {
        try {
            run(argv);
        } catch (RuntimeException | java.io.IOException e) {
            if ("1".equals(System.getenv("RIPPLE_DEBUG"))) {
                throw e;
            }
            System.err.println("오류: " + explain(e));
            System.exit(1);
        }
    }

    /** 사람이 읽을 한 줄 — 어떤 실패든 자바 오류 덩어리 대신 무엇이 문제이고 무엇을 하면 되는지 */
    public static String explain(Exception e) {
        Throwable c = e instanceof java.io.UncheckedIOException && e.getCause() != null ? e.getCause() : e;
        String msg = c.getMessage() == null ? c.getClass().getSimpleName() : c.getMessage();
        if (c instanceof java.nio.file.NoSuchFileException) {
            return "파일이나 폴더가 없습니다: " + msg;
        }
        if (c instanceof java.io.IOException) {
            return "파일을 읽거나 쓰지 못했습니다: " + msg;
        }
        if (c instanceof NumberFormatException) {
            return "숫자가 와야 할 자리에 다른 글자가 왔습니다 (" + msg + ")";
        }
        if (c instanceof IndexOutOfBoundsException) {
            return "명령에 줄 값이 모자랍니다 — `ripple help` 로 사용법을 보세요";
        }
        if (msg.startsWith("없는 세션")) {
            return msg + " — 분석 번호는 `ripple sessions` 로 봅니다";
        }
        if (c instanceof IllegalArgumentException || c instanceof IllegalStateException) {
            return msg;
        }
        return "뜻밖의 문제로 멈췄습니다 (" + c.getClass().getSimpleName() + ": " + msg + ") — 환경변수 RIPPLE_DEBUG=1 을 주고 다시 돌리면 자세한 기록이 나옵니다";
    }

    /** 분석 목록 — 다른 명령에 줄 분석 번호를 찾는다 (최근 것부터) */
    static void sessions(RippleEngine engine) {
        Path dir = engine.workDir.resolve("sessions");
        List<String[]> rows = new ArrayList<>();
        List<String> broken = new ArrayList<>();
        if (Files.isDirectory(dir)) {
            try (java.util.stream.Stream<Path> s = Files.list(dir)) {
                for (Path p : s.filter(x -> x.toString().endsWith(".json")).sorted(java.util.Comparator.reverseOrder()).toList()) {
                    String id = p.getFileName().toString().replace(".json", "");
                    try {
                        com.ripple.engine.Session ss = engine.get(id);
                        String title = ss.cr == null ? "" : Json.text(ss.cr, "title");
                        rows.add(new String[] {ss.id, ss.isComplete() ? "완료" : "진행 중 (" + ss.phase + ")", ss.mode == null ? "" : ss.mode,
                                title == null ? "" : title});
                    } catch (RippleEngine.BrokenSession e) {
                        broken.add(p.getFileName().toString());
                    } catch (RuntimeException e) {
                        // 분석 파일이 아닌 것
                    }
                }
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
        if (rows.isEmpty()) {
            System.out.println("분석이 아직 없습니다 (" + dir + ") — 대시보드의 '새 변경 요청'이나 Claude 채팅으로 분석을 시작하세요");
        }
        rows.sort((a, b) -> b[0].substring(Math.max(0, b[0].indexOf('-', 3) + 1)).compareTo(a[0].substring(Math.max(0, a[0].indexOf('-', 3) + 1))));
        for (String[] r : rows) {
            System.out.printf("%-30s %-22s %-5s %s%n", r[0], r[1], r[2], r[3]);
        }
        if (!broken.isEmpty()) {
            System.out.println("읽지 못한 분석 파일 " + broken.size() + "개: " + String.join(", ", broken));
        }
    }

    static void run(String[] argv) throws Exception {
        List<String> args = new ArrayList<>(List.of(argv));
        String root = option(args, "--root");
        String work = option(args, "--work");
        String cmd = args.isEmpty() ? "help" : args.remove(0);
        if ("help".equals(cmd) || "-h".equals(cmd) || "--help".equals(cmd)) {
            help();
            return;
        }
        Path rootPath = root != null ? Path.of(root) : findRoot();
        if ("mcp".equals(cmd) && !Files.isDirectory(rootPath.resolve("ripple-spec"))) {
            // 플러그인으로 설치하면 어느 폴더에서든 서버가 뜬다 — 준비 안 된 폴더에서는 죽지 않고 준비 방법을 안내한다
            System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8));
            McpServer.runSetupHelp(rootPath, VERSION, System.in, new FileOutputStream(FileDescriptor.out));
            return;
        }
        if ("init".equals(cmd)) {
            // 새 프로젝트 만들기 — 설정을 놓고 소스 폴더를 살펴 project.yaml 을 쓴다
            String name = option(args, "--name");
            String source = option(args, "--source");
            String contract = option(args, "--contract");
            String from = option(args, "--from");
            if (args.isEmpty() || name == null || source == null) {
                throw new IllegalArgumentException("사용법: ripple init <프로젝트 폴더> --name <프로젝트 이름> --source <소스 폴더> [--contract FIXED|CHANGE_ORDER] [--from <본뜰 ripple-spec 폴더>]");
            }
            com.ripple.spec.ProjectSetup.Result r = com.ripple.spec.ProjectSetup.create(Path.of(args.get(0)), name, source, contract, from == null ? null : Path.of(from));
            new RippleEngine(new Spec(r.root())).index();   // 만든 설정으로 실제로 열리는지 확인
            System.out.println("프로젝트를 만들었습니다: " + r.name() + " — " + r.root());
            System.out.println("찾은 것");
            r.found().forEach(x -> System.out.println("  " + x));
            System.out.println("아직 없는 것 (사람이 채울 것)");
            r.missing().forEach(x -> System.out.println("  " + x));
            return;
        }
        if ("manifest".equals(cmd)) {
            Path specDir = rootPath.resolve("ripple-spec");
            String content = Spec.renderManifest(specDir);
            if (args.contains("--write")) {
                Files2.write(specDir.resolve("manifest.yaml"), content);
                System.out.println("manifest.yaml 갱신 — specHash " + new Spec(rootPath).specHash);
            } else {
                List<String> errs = new Spec(rootPath).verifyManifest();
                System.out.println(errs.isEmpty() ? "매니페스트 일치" : String.join("\n", errs));
                System.exit(errs.isEmpty() ? 0 : 1);
            }
            return;
        }
        if ("scenario".equals(cmd)) {
            // 정액 사업 시나리오 — 변경요청을 순서대로 맞교환 계산 (scenarios/<이름>/scenario.yaml)
            Path dir = rootPath.resolve(args.isEmpty() ? "scenarios/public-fixed" : args.get(0));
            com.fasterxml.jackson.databind.JsonNode r = new com.ripple.harness.ScenarioRunner().run(dir);
            String md = com.ripple.harness.ScenarioRunner.markdown(r);
            Files2.write(dir.resolve("report.md"), md);
            System.out.println(md);
            System.out.println("→ " + dir.resolve("report.md"));
            return;
        }
        Spec spec = new Spec(rootPath);
        RippleEngine engine = work == null ? new RippleEngine(spec)
                : new RippleEngine(spec, Path.of(work), Clock.system(ZoneId.of("Asia/Seoul")));
        switch (cmd) {
            case "verify" -> {
                boolean ok = new Verifier(engine, System.out).run();
                System.exit(ok ? 0 : 1);
            }
            case "replay" -> {
                String target = args.isEmpty() ? "all" : args.get(0);
                List<String> ids = new ArrayList<>();
                if ("all".equals(target)) {
                    try (var s = Files.list(spec.crPath("gold"))) {
                        s.map(p -> p.getFileName().toString().replace(".json", "")).sorted().forEach(ids::add);
                    }
                } else {
                    ids.add(target);
                }
                for (String id : ids) {
                    Session s = Replayer.replay(engine, id, "replay");
                    System.out.printf("%s  범위=%s  위험도=%s(%d점)  참고소요=%s~%s MD  경고 %d  → %s%n", id,
                            Json.text(s.scope, "decision"), s.risk.path("level").asText(), s.risk.path("score").asInt(),
                            s.effort.path("min").asText(), s.effort.path("max").asText(), s.coherence.path("warnings").size(),
                            s.reportPath);
                }
            }
            case "validate-cr" -> {
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple validate-cr <CR-001 | 파일.xlsx | 파일.json>");
                }
                JsonNode cr = engine.crValidator().load(args.get(0));
                List<String> errors = engine.crValidator().validate(cr);
                System.out.println(Json.pretty(cr));
                if (errors.isEmpty()) {
                    // 형식은 맞아도 '[확인 필요]' 로 채운 칸이 있으면 그렇다고 말한다 — 빈 초안을 '통과'라고만 하지 않는다
                    List<String> unsure = engine.crValidator().unsure(cr);
                    System.out.println(unsure.isEmpty() ? "양식 검증 통과"
                            : "양식 검증 통과 — 단, 확인이 필요한 칸 " + unsure.size() + "개: " + String.join(", ", unsure)
                            + " (분석은 할 수 있지만 이 칸들은 분석서에 [확인 필요] 로 남습니다)");
                } else {
                    errors.forEach(System.out::println);
                    System.exit(1);
                }
            }
            case "sessions" -> sessions(engine);
            case "candidates" -> {
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple candidates CR-001  (정답셋이 있는 CR 번호)");
                }
                String id = args.get(0);
                JsonNode gold = Replayer.gold(engine, id);
                for (GraphQueries.Candidate c : engine.queries().candidates(RippleEngine.intentInput(gold.get("intent")))) {
                    System.out.println((c.enforced ? "* " : "  ") + c.key + "  " + c.evidence + "  " + c.reasons);
                }
            }
            case "knowledge" -> knowledge(engine, args);
            case "ingest" -> {
                boolean ok = ingest(engine, args);
                System.exit(ok ? 0 : 1);
            }
            case "deliverable" -> deliverable(engine, args);
            case "test-script" -> {
                // 화면 시험 스크립트 뼈대 (Playwright) — 조작·확인은 사람이 적는다
                String baseUrl = option(args, "--base-url");
                String out = option(args, "--out");
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple test-script <분석 번호> [--base-url http://시험서버] [--out 폴더]");
                }
                Session s = engine.get(args.get(0));
                if (!s.isComplete()) {
                    throw new IllegalStateException("분석이 끝난 세션만 시험 스크립트를 만들 수 있습니다 (현재 " + s.phase + ")");
                }
                Path dir = out == null ? engine.workDir.resolve("test-scripts").resolve(s.id) : Path.of(out);
                Path f = dir.resolve(com.ripple.deliverable.TestScript.FILE);
                Files2.write(f, com.ripple.deliverable.TestScript.generate(s, engine.index(), baseUrl));
                System.out.printf("화면 시험 %d건 (전체 시험 항목 %d건 중 화면 주소가 있는 것) → %s%n",
                        com.ripple.deliverable.TestScript.cases(s, engine.index()).size(), com.ripple.deliverable.TestScript.ids(s).size(), f);
            }
            case "test-kit" -> {
                // 화면 시험 도구 묶음 — 테스트케이스 → STEP → 캡처 3종 기록을 남기는 Playwright 폴더
                String baseUrl = option(args, "--base-url");
                String out = option(args, "--out");
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple test-kit <분석 번호> [--base-url http://시험서버] [--out 폴더]");
                }
                Session s = engine.get(args.get(0));
                if (!s.isComplete()) {
                    throw new IllegalStateException("분석이 끝난 세션만 시험 도구를 만들 수 있습니다 (현재 " + s.phase + ")");
                }
                Path dir = out == null ? engine.workDir.resolve("screen-test").resolve(s.id) : Path.of(out);
                List<String> made = com.ripple.deliverable.TestKit.write(dir, s, engine.index(), baseUrl);
                System.out.println("화면 시험 도구 → " + dir);
                made.forEach(m -> System.out.println("  " + m));
                System.out.println("이 분석의 시험 항목 " + com.ripple.deliverable.TestScript.ids(s).size() + "건:");
                com.ripple.deliverable.TestKit.items(s, engine.index()).forEach((id, d) -> System.out.println("  " + id + "  " + d));
                System.out.println("다음: " + com.ripple.deliverable.TestKit.SPEC + " 에 테스트케이스를 적고 → npx playwright test → ripple fill " + s.id + " <양식.docx> --run " + dir.resolve("run"));
            }
            case "relink" -> {
                // 연계 갱신 — 다시 분석한 변경요청의 산출물을 새 분석에 맞춘다. --apply 없이는 계획만 보여 준다
                String scopeOpt = option(args, "--scope");
                boolean apply = args.remove("--apply");
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple relink <새 분석 번호> [--scope docs,design,tests] [--apply]  (--apply 없이는 계획만)");
                }
                Session s = engine.get(args.get(0));
                com.fasterxml.jackson.databind.node.ObjectNode plan = com.ripple.deliverable.Linkage.plan(engine, s);
                if (!plan.path("hasPrevious").asBoolean()) {
                    System.out.println(plan.path("note").asText());
                    break;
                }
                System.out.println("이전 분석 " + plan.path("previousId").asText() + " → 새 분석 " + s.id);
                com.fasterxml.jackson.databind.JsonNode ch = plan.path("changes");
                System.out.println("달라진 것: 요청 " + (ch.path("request").isEmpty() ? "같음" : ch.path("request")) + " · 고칠 곳 추가 " + ch.path("added").size()
                        + " · 빠짐 " + ch.path("removed").size() + " · 내용 바뀜 " + ch.path("changed").size()
                        + (ch.path("renamed").isEmpty() ? "" : " · 이름만 달라진 같은 대상 " + ch.path("renamed").size()));
                ch.path("renamed").forEach(r -> System.out.println("    " + r.path("note").asText()));
                for (com.fasterxml.jackson.databind.JsonNode sc : plan.path("scopes")) {
                    System.out.println("[" + sc.path("key").asText() + "] " + sc.path("name").asText() + " — " + sc.path("will").asText());
                    sc.path("items").forEach(it -> System.out.println("    " + it.path("state").asText() + "  " + it.path("name").asText() + " — " + it.path("note").asText()));
                }
                plan.path("baseline").forEach(b -> System.out.println("(담당자가 고칠 기준 산출물) " + b.path("name").asText() + ": " + b.path("ids").asText()));
                if (!apply) {
                    System.out.println("계획만 보여 드렸습니다. 갱신하려면 범위를 골라 --apply 를 붙이세요 (예: --scope docs,design --apply)");
                    break;
                }
                java.util.Set<String> scope = new java.util.LinkedHashSet<>(scopeOpt == null ? com.ripple.deliverable.Linkage.SCOPES : List.of(scopeOpt.split("\\s*,\\s*")));
                com.fasterxml.jackson.databind.node.ObjectNode res = com.ripple.deliverable.Linkage.apply(engine, s, scope,
                        java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' '));
                System.out.println("갱신 결과");
                for (com.fasterxml.jackson.databind.JsonNode d : res.path("done")) {
                    System.out.println("  [" + d.path("scope").asText() + "] " + d.path("summary").asText());
                    d.path("errors").forEach(e -> System.out.println("      " + e.asText()));
                    d.path("skipped").forEach(e -> System.out.println("      이어받지 않음: " + e.asText()));
                }
            }
            case "evidence" -> {
                // 시험 결과·캡처 올리기 — 검사에 걸리면 하나도 받지 않고 이유를 알려 준다
                if (args.size() < 2) {
                    throw new IllegalArgumentException("사용법: ripple evidence <분석 번호> <결과 폴더>  (results.json 또는 results/*.json + 캡처 파일)");
                }
                Session s = engine.get(args.get(0));
                if (!s.isComplete()) {
                    throw new IllegalStateException("분석이 끝난 세션만 시험 결과를 올릴 수 있습니다 (현재 " + s.phase + ")");
                }
                boolean capture = com.ripple.deliverable.Layout.load(engine.spec.root).captureRequired();
                System.out.println(capture ? "양식이 화면 캡처를 요구합니다 (deliverables.yaml 의 capture: required) — 캡처 없는 통과는 받지 않습니다"
                        : "양식이 화면 캡처를 요구하지 않습니다 — 성공·실패 결과만 받습니다 (캡처를 넣으려면 deliverables.yaml 에 testResult: {capture: required})");
                com.ripple.deliverable.EvidenceStore.Result r = new com.ripple.deliverable.EvidenceStore(engine.workDir)
                        .importFrom(s.id, Path.of(args.get(1)), com.ripple.deliverable.TestScript.ids(s), capture);
                String ts = java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ');
                if (r.ok()) {
                    engine.decisions().record(ts, s.id, "EVIDENCE", "ACCEPT", r.accepted() + "건 " + r.byStatus(), args.get(1), "");
                    System.out.println("시험 결과 " + r.accepted() + "건을 받았습니다 " + r.byStatus());
                    System.out.println("결과서: ripple deliverable " + s.id + " --type testResult --format docx");
                } else {
                    engine.decisions().record(ts, s.id, "EVIDENCE", "REJECT", r.errors().size() + "건 거부", args.get(1), String.join(" / ", r.errors()));
                    System.out.println("받지 않았습니다 — 아래를 고쳐 다시 올리세요 (" + r.errors().size() + "건)");
                    r.errors().forEach(e -> System.out.println("  " + e));
                    System.exit(1);
                }
            }
            case "design" -> {
                // 설계 내용 올리기 — 분석설계서의 '바꿀 내용'을 채운다. 검사에 걸리면 하나도 받지 않는다
                if (args.size() < 2) {
                    throw new IllegalArgumentException("사용법: ripple design <분석 번호> <설계 파일.json>  ({\"by\":\"작성자\",\"items\":[{\"target\",\"asIs\",\"toBe\",\"refs\":[\"경로:줄\"]}]})");
                }
                Session s = engine.get(args.get(0));
                if (!s.isComplete()) {
                    throw new IllegalStateException("분석이 끝난 세션만 설계를 올릴 수 있습니다 (현재 " + s.phase + ")");
                }
                String ts = java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ');
                com.ripple.deliverable.DesignStore.Result r = new com.ripple.deliverable.DesignStore(engine.workDir)
                        .importFrom(s, Path.of(args.get(1)), engine.spec, ts);
                if (r.ok()) {
                    engine.decisions().record(ts, s.id, "DESIGN", "ACCEPT", r.accepted() + "건 (변경 대상 " + r.total() + "곳)", args.get(1), "");
                    System.out.println("설계 " + r.accepted() + "건을 받았습니다 (변경 대상 " + r.total() + "곳)");
                    System.out.println("분석설계서: ripple deliverable " + s.id + " --type design --format docx");
                } else {
                    engine.decisions().record(ts, s.id, "DESIGN", "REJECT", r.errors().size() + "건 거부", args.get(1), String.join(" / ", r.errors()));
                    System.out.println("받지 않았습니다 — 아래를 고쳐 다시 올리세요 (" + r.errors().size() + "건)");
                    r.errors().forEach(e -> System.out.println("  " + e));
                    System.exit(1);
                }
            }
            case "baseline" -> {
                // 기준 산출물 6종 — 지금 상태 보기 · 엑셀 올리기 (열 이름으로 맞춰 읽고 그 자리에 둔다)
                String sub = args.isEmpty() ? "list" : args.remove(0);
                RippleEngine fresh = engine;
                if ("add".equals(sub) && args.size() >= 2) {
                    Path src = Path.of(args.get(1));
                    String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
                    com.fasterxml.jackson.databind.node.ObjectNode r = com.ripple.index.BaselineArtifacts.add(engine.spec, args.get(0),
                            src.getFileName().toString(), java.nio.file.Files.readAllBytes(src), stamp);
                    System.out.println(r.path("label").asText() + " " + r.path("rows").asInt() + "행 → " + r.path("file").asText()
                            + " (머리글 " + r.path("headerRow").asInt() + "행)");
                    r.path("mapped").forEach(m -> System.out.println("  " + m.path("column").asText() + " ← " + m.path("from").asText()));
                    if (r.path("empty").size() > 0) {
                        System.out.println("  못 찾아 비운 열: " + Json.strings(r, "empty"));
                    }
                    if (r.path("unused").size() > 0) {
                        System.out.println("  읽지 않은 열: " + Json.strings(r, "unused"));
                    }
                    if (r.path("skipped").asInt() > 0) {
                        System.out.println("  번호 칸이 비어 읽지 않은 줄 " + r.path("skipped").asInt() + "개");
                    }
                    if (r.has("replaced")) {
                        System.out.println("  전에 있던 파일은 " + r.path("replaced").asText() + " 로 옮겼습니다");
                    }
                    System.out.println("이미 끝낸 분석은 바뀌지 않습니다 — 다시 분석한 뒤 relink 로 산출물을 맞추세요");
                    fresh = new RippleEngine(new Spec(engine.spec.root));
                } else if (!"list".equals(sub)) {
                    throw new IllegalArgumentException("사용법: ripple baseline  |  ripple baseline add <종류> <파일.xlsx>  — 종류: "
                            + com.ripple.index.BaselineArtifacts.KINDS.stream().map(k -> k.key()).toList());
                }
                com.fasterxml.jackson.databind.node.ObjectNode st = com.ripple.index.BaselineArtifacts.status(fresh.spec, fresh.index());
                System.out.println("기준 산출물 " + st.path("have").asInt() + "/" + st.path("total").asInt());
                st.path("items").forEach(it -> System.out.println("  " + (it.path("exists").asBoolean() ? "있음" : "없음") + "  " + it.path("key").asText()
                        + "  " + it.path("label").asText() + (it.path("exists").asBoolean() ? "  " + it.path("rows").asInt() + "행" : "") + "  (" + it.path("file").asText() + ")"));
                st.path("checks").forEach(c -> {
                    System.out.println("  " + (c.path("ok").asBoolean() ? "맞음" : "확인") + "  " + c.path("text").asText());
                    c.path("examples").forEach(e -> System.out.println("        " + e.asText()));
                    if (c.path("more").asInt() > 0) {
                        System.out.println("        … 외 " + c.path("more").asInt() + "건");
                    }
                });
            }
            case "template" -> {
                // 프로젝트에 산출물 양식 등록 — 한 번 등록하면 그 종류를 워드로 뽑을 때 자동으로 그 양식에 채운다
                String type = option(args, "--type");
                String sub = args.isEmpty() ? "list" : args.remove(0);
                if ("list".equals(sub)) {
                    java.util.Map<String, String> es = com.ripple.deliverable.TemplateRegistry.load(engine.spec.root).entries();
                    if (es.isEmpty()) {
                        System.out.println("등록한 양식이 없습니다 — ripple template add <양식.docx|.xlsx>");
                    }
                    es.forEach((t, f) -> System.out.println(com.ripple.deliverable.Deliverables.nameOf(t) + " (" + t + ")  ←  " + f));
                } else if ("add".equals(sub) && !args.isEmpty()) {
                    Path src = Path.of(args.get(0));
                    com.ripple.ingest.Extracted x = com.ripple.deliverable.TemplateRegistry.read(src);
                    com.ripple.deliverable.Deliverables dv = new com.ripple.deliverable.Deliverables(engine.spec, engine.index());
                    List<com.ripple.deliverable.TemplateRegistry.Guess> gs = com.ripple.deliverable.TemplateRegistry.guess(src.getFileName().toString(), x, dv);
                    if (type == null) {
                        System.out.println("어느 산출물의 양식인지 맞춰 본 결과 (이름 · 이어지는 구역 · 이어지는 표)");
                        gs.forEach(g -> System.out.printf("  %-10s %s  이름 %s · 구역 %d · 표 %d%n", g.type(), com.ripple.deliverable.Deliverables.nameOf(g.type()),
                                g.nameMatch() ? "맞음" : "—", g.sections(), g.tables()));
                        if (!com.ripple.deliverable.TemplateRegistry.confident(gs)) {
                            System.out.println("뚜렷하지 않아 등록하지 않았습니다 — --type 으로 정해 주세요 (예: --type " + gs.get(0).type() + ")");
                            System.exit(1);
                        }
                        type = gs.get(0).type();
                    }
                    boolean capture = com.ripple.deliverable.TemplateReader.wantsCapture(com.ripple.deliverable.TemplateReader.outline(x));
                    boolean excel = src.getFileName().toString().toLowerCase().endsWith(".xlsx");
                    if (excel) {
                        // 엑셀 양식은 구역·열 구성도 같이 뽑아 둔다 (워드·마크다운으로 뽑을 때 쓴다)
                        String yaml = com.ripple.deliverable.TemplateReader.suggest(src.getFileName().toString(), com.ripple.deliverable.TemplateReader.outline(x), dv.skeleton(type));
                        com.ripple.deliverable.TemplateRegistry.register(engine.spec.root, type, src, src.getFileName().toString(), capture, yaml);
                    } else {
                        com.ripple.deliverable.TemplateRegistry.register(engine.spec.root, type, src, capture);
                    }
                    System.out.println("등록: " + com.ripple.deliverable.Deliverables.nameOf(type) + " (" + type + ")  ←  " + src.getFileName()
                            + (capture ? "  · 캡처 칸이 있어 이 프로젝트는 화면 캡처를 요구합니다" : ""));
                    // 미리 보기 — 내용 없는 뼈대로 채워 보아, 어느 표가 채워지고 어느 표가 남는지 알려 준다
                    com.ripple.deliverable.TemplateFiller.Report rep = excel
                            ? com.ripple.deliverable.XlsxFiller.fill(Files.readAllBytes(src), dv.skeleton(type)).report()
                            : com.ripple.deliverable.TemplateFiller.fill(Files.readAllBytes(src), dv.skeleton(type)).report();
                    System.out.println("이 양식에서 리플이 채울 곳");
                    rep.tables.forEach(t -> System.out.println("  " + t.replaceAll(" \\(\\d+행\\)$", "")));
                    if (!rep.untouched.isEmpty()) {
                        System.out.println("채우지 못하는 표 (사람이 채움)");
                        rep.untouched.forEach(t -> System.out.println("  " + t));
                    }
                    if (!rep.unmappedColumns.isEmpty()) {
                        System.out.println("채우지 못하는 열");
                        rep.unmappedColumns.forEach(t -> System.out.println("  " + t));
                    }
                    System.out.println("이제 'ripple deliverable <분석 번호> --type " + type + " --format " + (excel ? "xlsx" : "docx") + "' 가 이 양식에 채웁니다");
                } else {
                    throw new IllegalArgumentException("사용법: ripple template add <양식.docx|.xlsx> [--type <산출물 종류>]  |  ripple template list");
                }
            }
            case "fill" -> {
                // 회사 워드 양식에 직접 채우기 — 양식의 모양은 그대로 두고 내용만 넣는다
                String type = option(args, "--type");
                String out = option(args, "--out");
                String runDir = option(args, "--run");
                if (runDir != null && args.size() >= 2) {
                    // 테스트케이스 블록 양식 — 시험 기록(테스트케이스 → STEP → 캡처 3종)을 검사한 뒤 블록을 복사해 채운다
                    Session ts = engine.get(args.get(0));
                    Path tplFile = Path.of(args.get(1));
                    com.ripple.deliverable.TestRunFiller.Result tr = com.ripple.deliverable.TestRunFiller.fill(Files.readAllBytes(tplFile), ts,
                            com.ripple.util.Yaml.str(engine.spec.project, "name"), Path.of(runDir), com.ripple.deliverable.TestScript.ids(ts));
                    String when = java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ');
                    if (!tr.ok()) {
                        engine.decisions().record(when, ts.id, "EVIDENCE", "REJECT", tr.errors().size() + "건 거부", runDir, String.join(" / ", tr.errors()));
                        System.out.println("시험 기록을 받지 않았습니다 — 아래를 고쳐 다시 하세요 (" + tr.errors().size() + "건)");
                        tr.errors().forEach(e -> System.out.println("  " + e));
                        System.exit(1);
                    }
                    Path tp = out != null ? Path.of(out) : engine.workDir.resolve("deliverables").resolve(ts.crId + "_단위통합테스트결과서.docx");
                    if (tp.getParent() != null) {
                        Files.createDirectories(tp.getParent());
                    }
                    Files.write(tp, tr.docx());
                    engine.decisions().record(when, ts.id, "EXPORT", "TEMPLATE", tp.getFileName().toString(), tplFile.getFileName().toString(), tr.report().get(0));
                    System.out.println("테스트 결과서 — 양식 '" + tplFile.getFileName() + "' 에 채움 → " + tp);
                    tr.report().forEach(r -> System.out.println("  " + r));
                    break;
                }
                if (args.size() < 2 || type == null) {
                    throw new IllegalArgumentException("사용법: ripple fill <분석 번호> <양식.docx|.xlsx> --type <산출물 종류> [--out 파일]");
                }
                Session s = engine.get(args.get(0));
                Path tpl = Path.of(args.get(1));
                String ext = tpl.getFileName().toString().toLowerCase().endsWith(".xlsx") ? "xlsx" : "docx";
                if (!tpl.getFileName().toString().toLowerCase().endsWith("." + ext)) {
                    throw new IllegalArgumentException("워드(.docx)·엑셀(.xlsx) 양식만 채웁니다. 한글·PDF 양식은 layout-from 으로 구역·열 구성만 맞출 수 있습니다");
                }
                com.ripple.deliverable.Doc d = new com.ripple.deliverable.Deliverables(engine.spec, engine.index(),
                        new com.ripple.deliverable.EvidenceStore(engine.workDir))
                        .designs(new com.ripple.deliverable.DesignStore(engine.workDir)).build(s, type);
                byte[] filled;
                com.ripple.deliverable.TemplateFiller.Report rep;
                if ("xlsx".equals(ext)) {
                    com.ripple.deliverable.XlsxFiller.Result xr = com.ripple.deliverable.XlsxFiller.fill(Files.readAllBytes(tpl), d);
                    filled = xr.xlsx();
                    rep = xr.report();
                } else {
                    com.ripple.deliverable.TemplateFiller.Result r = com.ripple.deliverable.TemplateFiller.fill(Files.readAllBytes(tpl), d);
                    filled = r.docx();
                    rep = r.report();
                }
                Path p = out != null ? Path.of(out) : engine.workDir.resolve("deliverables")
                        .resolve(com.ripple.deliverable.Deliverables.fileName(s, type, ext).replace("." + ext, "_양식." + ext));
                if (p.getParent() != null) {
                    Files.createDirectories(p.getParent());
                }
                Files.write(p, filled);
                engine.decisions().record(java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' '), s.id, "EXPORT", "TEMPLATE",
                        p.getFileName().toString(), tpl.getFileName().toString(), "표 " + rep.tables.size() + " · 항목 칸 " + rep.labels.size());
                System.out.println(com.ripple.deliverable.Deliverables.nameOf(type) + " — 양식 '" + tpl.getFileName() + "' 에 채움 → " + p);
                System.out.print(rep.text());
            }
            case "layout-from" -> {
                // 회사 양식 파일 → 양식 설정 초안 (deliverables.yaml 에 붙여 넣고 고친다)
                String type = option(args, "--type");
                String out = option(args, "--out");
                if (args.isEmpty() || type == null) {
                    throw new IllegalArgumentException("사용법: ripple layout-from <양식 파일> --type <산출물 종류> [--out 파일]  — 종류: "
                            + String.join(", ", com.ripple.deliverable.Deliverables.TYPES.keySet()));
                }
                Path f = Path.of(args.get(0));
                com.ripple.ingest.Extracted x = com.ripple.ingest.DocParser.parse(f.getFileName().toString(), Files.readAllBytes(f));
                if (!x.status.usable()) {
                    throw new IllegalArgumentException("양식 파일을 읽지 못했습니다 — " + x.status.label + (x.statusDetail == null ? "" : ": " + x.statusDetail));
                }
                com.ripple.deliverable.Doc base = new com.ripple.deliverable.Deliverables(engine.spec, engine.index()).skeleton(type);
                String yaml = com.ripple.deliverable.TemplateReader.suggest(f.getFileName().toString(),
                        com.ripple.deliverable.TemplateReader.outline(x), base);
                if (out == null) {
                    System.out.println(yaml);
                } else {
                    Files2.write(Path.of(out), yaml);
                    System.out.println("양식 설정 초안 → " + out + "  (읽은 줄 " + x.lines.size() + ", 경고 " + x.warnings.size() + ")");
                }
                x.warnings.forEach(w -> System.out.println("  경고: " + w));
            }
            case "usage" -> {
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple usage <분석 번호>");
                }
                System.out.println(Json.pretty(engine.usage().summary(engine.get(args.get(0)).id)));
            }
            case "export-skill" -> System.out.println("생성: " + SkillExporter.write(spec) + " (spec " + spec.specHash + ")");
            case "mcp" -> {
                System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8));
                new McpServer(new RippleTools(engine, "chat"), VERSION)
                        .run(System.in, new FileOutputStream(FileDescriptor.out));
                // 채팅이 끝나면(입력 닫힘) 채팅 중에 켠 대시보드까지 함께 끈다 — 남은 프로그램이 포트를 붙잡지 않게
                System.exit(0);
            }
            case "dashboard" -> {
                String portOpt = option(args, "--port");
                int port;
                try {
                    port = portOpt == null ? 8787 : Integer.parseInt(portOpt.strip());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("--port 에는 숫자를 줍니다 (예: --port 9000) — 받은 값: " + portOpt);
                }
                if (port < 0 || port > 65535) {
                    throw new IllegalArgumentException("--port 는 0~65535 사이여야 합니다 — 받은 값: " + portOpt);
                }
                com.ripple.web.DashboardServer server = new com.ripple.web.DashboardServer(engine);
                int actual;
                try {
                    actual = server.start(port);
                } catch (java.net.BindException e) {
                    System.err.println("[오류] 포트 " + port + " 을(를) 이미 다른 프로그램이 쓰고 있습니다. 리플이 이미 켜져 있다면 그 화면을 쓰고, "
                            + "아니면 다른 포트로 시작하세요: 대시보드_실행.bat --port " + (port + 1));
                    System.exit(2);
                    return;
                }
                System.out.println("Ripple 대시보드: http://127.0.0.1:" + actual + "  (종료: Ctrl+C)");
                Thread.currentThread().join();
            }
            case "tool" -> {
                // 한 번에 도구 하나 호출 — 세션은 work/sessions 에 저장되어 다음 호출로 이어진다 (실측 실험·스크립트용)
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple tool <도구 이름> ['{json}' | @파일.json]");
                }
                String name = args.remove(0);
                String raw = args.isEmpty() ? "{}" : String.join(" ", args);
                if (raw.startsWith("@")) {
                    raw = Files.readString(Path.of(raw.substring(1)), StandardCharsets.UTF_8);
                }
                JsonNode toolOut = new RippleTools(engine, "chat").call(name, Json.MAPPER.readTree(raw));
                new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8).println(Json.pretty(toolOut));
                if (toolOut.has("error")) {
                    // 스크립트가 실패를 알 수 있게 — 거부(accepted=false)는 정상 응답이라 0 이다
                    System.exit(1);
                }
            }
            case "api" -> {
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple api CR-001  또는  ripple api \"요청 문장\"");
                }
                // CR 번호 대신 문장을 주면(띄어쓰기 포함 여러 낱말) 요청서 초안부터 시작한다
                System.out.println(Json.pretty(new ApiOrchestrator(engine).run(String.join(" ", args))));
            }
            default -> {
                System.err.println("알 수 없는 명령: " + cmd);
                help();
                System.exit(2);
            }
        }
    }

    /** ripple knowledge search "질의" [--type past-cr] | similar CR-001 | list */
    private static void knowledge(RippleEngine engine, List<String> args) {
        com.ripple.knowledge.KnowledgeIndex ix = engine.knowledge();
        String type = option(args, "--type");
        String sub = args.isEmpty() ? "list" : args.remove(0);
        switch (sub) {
            case "search" -> {
                String q = String.join(" ", args);
                if (q.isBlank()) {
                    throw new IllegalArgumentException("사용법: ripple knowledge search <찾을 말> [--type glossary|past-cr|contract|…]");
                }
                var hits = ix.search(q, type, 5);
                if (hits.isEmpty()) {
                    System.out.println("찾은 문서가 없습니다: \"" + q + "\" (승인한 문서만 찾습니다 — `ripple knowledge` 로 색인 현황을 봅니다)");
                }
                for (var h : hits) {
                    System.out.printf("%-14s %-9s %6.3f  %s%n      근거 %s  \"%s\"%n", h.doc().id, h.doc().type, h.score(), h.doc().title,
                            h.evidence(), h.quote());
                    if (h.source() != null) {
                        System.out.println("      원본 " + h.source());
                    }
                }
            }
            case "similar" -> {
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple knowledge similar CR-001");
                }
                String crId = args.get(0);
                JsonNode cr = engine.crValidator().load(crId);
                JsonNode gold = Replayer.gold(engine, crId);
                String text = Json.text(cr, "title") + " " + Json.text(cr, "content");
                for (var h : ix.similarCrs(text, Json.strings(gold.get("intent"), "changeTypes"), 5)) {
                    System.out.printf("%-14s %6.3f  %-28s 실적 %s MD · 위험 %s · 결함 %s  유형 %s%n", h.doc().id, h.score(), h.doc().title,
                            h.doc().number("actualMd"), h.doc().meta.get("risk"), h.doc().meta.get("defectsAfter"),
                            h.doc().strings("changeTypes"));
                }
            }
            case "approve", "draft" -> {
                if (args.isEmpty()) {
                    throw new IllegalArgumentException("사용법: ripple knowledge approve DOC-1A2B3C4D");
                }
                for (String id : args) {
                    engine.ingestor().setStatusById(id, sub.equals("approve") ? "approved" : "draft");
                    System.out.println(id + " → " + (sub.equals("approve") ? "승인 (검색에 포함)" : "초안 (검색에서 뺌)"));
                }
            }
            default -> {
                System.out.println("지식 문서 " + ix.all().size() + "건, 색인 " + ix.indexed().size() + "건 " + ix.countByType()
                        + ", 어휘 " + ix.vocabularySize() + ", 빌드 " + ix.buildMillis + "ms");
                ix.errors().forEach(e -> System.out.println("  ✗ " + e));
            }
        }
    }

    /** ripple ingest <파일|폴더>... [--type doc] [--approve] [--title 제목] — 여러 형식 문서를 지식 문서로. 하나라도 못 읽으면 종료 코드 1. */
    private static boolean ingest(RippleEngine engine, List<String> args) throws Exception {
        String type = option(args, "--type");
        String title = option(args, "--title");
        boolean approve = args.remove("--approve");
        if (args.isEmpty()) {
            throw new IllegalArgumentException("사용법: ripple ingest <파일|폴더>... [--type doc|contract|design|minutes|security|procedure] [--approve] [--title 제목]");
        }
        com.ripple.ingest.Ingestor ing = engine.ingestor();
        var opt = new com.ripple.ingest.Ingestor.Options(type == null ? "doc" : type, approve, title);
        List<com.ripple.ingest.Ingestor.Result> results = new ArrayList<>();
        for (String a : args) {
            Path p = Path.of(a);
            if (Files.isDirectory(p)) {
                results.addAll(ing.ingestFolder(p, opt));
            } else {
                results.add(ing.ingest(p.getFileName().toString(), Files.readAllBytes(p), opt));
            }
        }
        PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
        boolean ok = true;
        for (var r : results) {
            String mark = r.saved() || r.duplicate() ? (r.status().equals("OK") ? "✓" : "!") : "✗";
            out.printf("%s %-28s %-16s %s%n", mark, r.file(), r.statusLabel(),
                    r.docId() == null ? "" : r.docId() + (r.duplicate() ? " (이미 있음)" : "") + " · " + ("approved".equals(r.docStatus()) ? "검색에 포함" : "승인 대기"));
            if (r.chars() > 0) {
                out.printf("    %s%s · 글자 %,d · 깨짐 %.1f%%%s%n", r.format(), r.pages() > 0 ? " " + r.pages() + ("pdf".equals(r.format()) ? "쪽" : "개") : "",
                        r.chars(), r.broken() * 100, r.removed() > 0 ? " · 머리말·꼬리말·쪽번호 " + r.removed() + "줄 뺌" : "");
            }
            if (r.detail() != null && !r.detail().isBlank()) {
                out.println("    → " + r.detail());
            }
            for (String w : r.warnings()) {
                if (r.detail() == null || !r.detail().contains(w)) {
                    out.println("    · " + w);
                }
            }
            ok &= r.saved() || r.duplicate();
        }
        long saved = results.stream().filter(com.ripple.ingest.Ingestor.Result::saved).count();
        out.printf("%n%d개 중 %d개 저장 (knowledge/%s/)%s%n", results.size(), saved, ing.folder().getFileName(),
                approve ? "" : " — 내용을 확인한 뒤 'ripple knowledge approve DOC-…' 또는 대시보드 '지식 문서'에서 승인하면 검색에 들어갑니다");
        return ok;
    }

    /** 산출물 초안 만들기 — 분석이 끝난 세션에서 요구사항 정의서·전환계획서·테스트 시나리오를 파일로. */
    private static void deliverable(RippleEngine engine, List<String> args) throws Exception {
        String type = option(args, "--type");
        String format = option(args, "--format");
        String out = option(args, "--out");
        boolean layout = args.remove("--layout");
        if (args.isEmpty()) {
            throw new IllegalArgumentException("사용법: ripple deliverable <분석 번호> [--type <산출물 종류>|all] "
                    + "[--format xlsx|docx|hwpx|pdf|md|all] [--out 폴더] [--layout]  — 종류: "
                    + String.join(", ", com.ripple.deliverable.Deliverables.TYPES.keySet()) + ", " + com.ripple.deliverable.Deliverables.TEST_RESULT
                    + "  · 분석 번호는 `ripple sessions`");
        }
        Session s = engine.get(args.get(0));
        com.ripple.deliverable.Deliverables dv = new com.ripple.deliverable.Deliverables(engine.spec, engine.index(),
                new com.ripple.deliverable.EvidenceStore(engine.workDir))
                .designs(new com.ripple.deliverable.DesignStore(engine.workDir));
        List<String> types = type == null || "all".equals(type) ? dv.available(s) : List.of(type);
        List<String> formats = format == null ? List.of("xlsx") : "all".equals(format) ? com.ripple.deliverable.DocRenderer.FORMATS : List.of(format);
        Path dir = out == null ? engine.workDir.resolve("deliverables") : Path.of(out);
        for (String t : types) {
            com.ripple.deliverable.Doc d = dv.build(s, t);
            if (layout) {
                // 양식을 바꿀 때 베껴 쓸 설정 — 저장소 최상위 deliverables.yaml 에 붙여 넣고 고친다
                System.out.println(com.ripple.deliverable.Layout.describe(d));
                continue;
            }
            for (String f : formats) {
                Path p = dir.resolve(com.ripple.deliverable.Deliverables.fileName(s, t, f));
                Files.createDirectories(dir);
                byte[] b;
                // 이 프로젝트에 그 산출물의 워드 양식을 등록해 두었으면 그 양식에 채운다
                Path tpl = "docx".equals(f) ? com.ripple.deliverable.TemplateRegistry.load(engine.spec.root).fileFor(t) : null;
                if (tpl != null) {
                    com.ripple.deliverable.TemplateFiller.Result fr = com.ripple.deliverable.TemplateFiller.fill(Files.readAllBytes(tpl), d);
                    b = fr.docx();
                    System.out.println("  등록한 양식 '" + tpl.getFileName() + "' 에 채움 — 표 " + fr.report().tables.size() + "개 · 항목 칸 "
                            + fr.report().labels.size() + "개 · 손대지 않은 표 " + fr.report().untouched.size() + "개");
                } else {
                    Path xl = "xlsx".equals(f) ? com.ripple.deliverable.TemplateRegistry.load(engine.spec.root).xlsxFor(t) : null;
                    if (xl != null) {
                        com.ripple.deliverable.XlsxFiller.Result xr = com.ripple.deliverable.XlsxFiller.fill(Files.readAllBytes(xl), d);
                        b = xr.xlsx();
                        System.out.println("  등록한 엑셀 양식 '" + xl.getFileName() + "' 에 채움 — 표 " + xr.report().tables.size() + "개 · 항목 칸 "
                                + xr.report().labels.size() + "개 · 손대지 않은 표 " + xr.report().untouched.size() + "개");
                    } else {
                        try {
                            b = com.ripple.deliverable.DocRenderer.render(d, f);
                        } catch (IllegalStateException e) {
                            // PDF 는 이 PC 의 브라우저가 있어야 한다 — 없으면 그 형식만 건너뛰고 사유를 알린다
                            System.out.println("  건너뜀 " + p.getFileName() + " — " + e.getMessage());
                            continue;
                        }
                    }
                }
                Files.write(p, b);
                if ("md".equals(f)) {
                    // 마크다운은 그림을 품지 못한다 — 문서 옆 '증적' 폴더에 함께 둔다
                    for (com.ripple.deliverable.Doc.Section sec : d.sections) {
                        for (com.ripple.deliverable.Doc.Image im : sec.images) {
                            Path img = dir.resolve(com.ripple.deliverable.DocRenderer.IMAGE_DIR).resolve(im.fileName());
                            Files.createDirectories(img.getParent());
                            Files.write(img, im.bytes());
                        }
                    }
                }
                engine.decisions().record(java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' '), s.id, "EXPORT", "DELIVERABLE", p.getFileName().toString(), "",
                        b.length + " bytes");
                System.out.printf("%s  사람이 채울 칸 %d · 작업 뒤 적을 칸 %d  → %s%n", com.ripple.deliverable.Deliverables.nameOf(t), d.countTbd(),
                        d.countAfter(), p);
            }
        }
    }

    private static String option(List<String> args, String name) {
        int i = args.indexOf(name);
        if (i >= 0 && i + 1 < args.size()) {
            String v = args.get(i + 1);
            args.remove(i + 1);
            args.remove(i);
            return v;
        }
        return null;
    }

    /** 현재 폴더에서 위로 올라가며 ripple-spec 이 있는 저장소 루트를 찾는다. */
    public static Path findRoot() {
        // 찾는 순서: RIPPLE_ROOT → (AI 도구가 알려 준) 프로젝트 폴더 → 지금 폴더. 각각 위로 올라가며 ripple-spec 을 찾는다
        String fixed = System.getenv("RIPPLE_ROOT");
        if (fixed != null && !fixed.isBlank()) {
            return Path.of(fixed.strip()).toAbsolutePath();
        }
        String project = System.getenv("CLAUDE_PROJECT_DIR");
        Path start = project != null && !project.isBlank() ? Path.of(project.strip()).toAbsolutePath() : Path.of("").toAbsolutePath();
        Path p = start;
        while (p != null) {
            if (Files.isDirectory(p.resolve("ripple-spec"))) {
                return p;
            }
            p = p.getParent();
        }
        return start;
    }

    private static void help() {
        System.out.println("""
                Ripple %s — 변경요청(CR) 영향도 자동 분석 하네스

                사용법: java -jar ripple.jar <명령> [--root 저장소경로] [--work 작업폴더]

                  verify               설정·양식·정답셋·그래프·게이트를 실제 실행해 검증하고 지표 출력
                  replay [CR-001|all]  정답셋을 에이전트 단계에 넣고 하네스 전 단계 실행 → 분석서 생성
                  validate-cr <파일>   CR 요청서(xlsx/json) 양식 검증
                  candidates CR-001    정답 INTENT 로 그래프 영향 후보 출력(필수 후보 *)
                  knowledge [search "질의" | similar CR-001 | approve DOC-…]  지식 문서(RAG) 색인 확인·검색·승인
                  ingest <파일|폴더>   PDF·워드·엑셀·파워포인트·한글(hwpx)·CSV 를 지식 문서로 [--type doc] [--approve]
                  sessions             분석 목록 — 다른 명령에 줄 분석 번호를 본다
                  usage <분석 번호>    AI 와 주고받은 양 (단계별 글자 수, API 방식은 실제 토큰 수)
                  test-script <분석 번호>  화면 시험 스크립트 뼈대(Playwright) [--base-url URL] [--out 폴더]
                  relink <새 분석 번호>    다시 분석한 변경요청의 산출물 연계 갱신 — 계획 보기 · [--scope docs,design,tests] [--apply]
                  test-kit <분석 번호>     화면 시험 도구 묶음 — STEP 별 캡처 3종 기록용 [--base-url URL] [--out 폴더]
                  evidence <분석 번호> <결과 폴더>  시험 결과·화면 캡처 올리기 (검사 후 보관) → 테스트 결과서
                  design <분석 번호> <설계 파일.json>  설계 내용 올리기 (검사 후 보관) → 분석설계서의 설계 칸
                  template add <양식.docx> [--type …]  이 프로젝트에 산출물 양식 등록 (어느 산출물 것인지 먼저 맞춰 봄) · template list
                  fill <분석 번호> <양식.docx> --type cutover  회사 워드 양식에 직접 채우기 (표지·결재란·모양 그대로)
                  fill <분석 번호> <양식.docx> --run <시험 기록 폴더>  테스트케이스 블록 양식에 시험 결과·STEP·캡처 채우기
                  layout-from <양식 파일> --type cutover  회사 양식(워드·엑셀·한글·PDF)에서 양식 설정 초안 만들기
                  deliverable <분석 번호>  산출물 초안 15종(요구사항 정의서·분석설계서·테스트 시나리오·전환계획서·추적표·보고서 등) [--type all] [--format xlsx|docx|hwpx|pdf|md|all] [--out 폴더]
                  export-skill         스펙에서 skills/ripple-cr-analysis/SKILL.md 생성
                  baseline [add <종류> <파일.xlsx>]  기준 산출물 6종 상태 보기 · 올리기 (열 이름으로 맞춰 읽는다)
                  init <폴더> --name <이름> --source <소스 폴더>   새 프로젝트 만들기 (설정을 놓고 소스 위치를 찾아 적는다)
                  manifest [--write]   스펙 매니페스트 지문 확인/갱신
                  dashboard [--port N] 대시보드 웹 화면 (기본 http://127.0.0.1:8787)
                  mcp                  MCP stdio 서버 (채팅 모드, API 키 불필요)
                  tool <도구> [json]   도구 하나 호출 (세션은 저장되어 이어짐)
                  api CR-001           API 모드 자동 실행 (환경변수 ANTHROPIC_API_KEY)
                """.formatted(VERSION));
    }
}
