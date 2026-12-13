package com.ripple.deliverable;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.Session;
import com.ripple.index.ArtifactIndex;
import com.ripple.util.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 변경요청 하나를 처리하면서 나오는 나머지 산출물 — 추적표, 프로그램 변경 목록, 코드 리뷰 결과서, 배포 요청서, 데이터 전환 결과서,
 * 가동보고서, 매뉴얼 변경분, 완료 보고서, 중간 보고서, 이슈·리스크 관리대장.
 *
 * 원칙은 다른 산출물과 같다.
 *  - 분석 결과, 올려 둔 설계, 검사를 통과한 시험 기록에 있는 것만 옮긴다. 문장을 지어내지 않는다.
 *  - 일이 끝나야 아는 칸(실제 변경, 반영 결과, 실적)은 [수행 후 기재], 사람이 정할 칸(담당, 조치)은 [확인 필요] 로 남긴다.
 *  - 설계가 없거나 시험을 안 했으면 '미작성', '미수행' 이라고 사실대로 적는다 — 빈 칸으로 감추지 않는다.
 * 그래서 가동보고서·완료 보고서처럼 반영 뒤의 사실이 필요한 문서는 뼈대와 계획 값까지만 채워진다.
 */
final class ProjectDocs {
    static final String RTM = "rtm";
    static final String PROGRAMS = "programs";
    static final String CODE_REVIEW = "codeReview";
    static final String DEPLOY = "deploy";
    static final String DATA = "dataMigration";
    static final String GO_LIVE = "goLive";
    static final String MANUAL = "manual";
    static final String COMPLETION = "completion";
    static final String PROGRESS = "progress";
    static final String ISSUES = "issues";

    private static final Map<String, String> VERDICT = Map.of("PASS", "성공", "FAIL", "실패", "HOLD", "보류");

    private ProjectDocs() {
    }

    static void names(Map<String, String> m) {
        m.put(RTM, "요구사항 추적표");
        m.put(PROGRAMS, "프로그램 변경 목록");
        m.put(CODE_REVIEW, "코드 리뷰 결과서");
        m.put(DEPLOY, "배포 요청서");
        m.put(DATA, "데이터 전환 결과서");
        m.put(GO_LIVE, "가동보고서");
        m.put(MANUAL, "매뉴얼 변경분");
        m.put(COMPLETION, "완료 보고서");
        m.put(PROGRESS, "중간 보고서");
        m.put(ISSUES, "이슈·리스크 관리대장");
    }

    /** 이 종류면 문서를, 아니면 null. */
    static Doc build(Deliverables dv, Session s, String type) {
        return switch (type) {
            case RTM -> rtm(dv, s);
            case PROGRAMS -> programs(dv, s);
            case CODE_REVIEW -> codeReview(dv, s);
            case DEPLOY -> deploy(dv, s);
            case DATA -> dataMigration(dv, s);
            case GO_LIVE -> goLive(dv, s);
            case MANUAL -> manual(dv, s);
            case COMPLETION -> completion(dv, s);
            case PROGRESS -> progress(dv, s);
            case ISSUES -> issues(dv, s);
            default -> null;
        };
    }

    // ---------------------------------------------------------------- 공통

    private static String tx(JsonNode n, String f) {
        return Deliverables.tx(n, f);
    }

    private static String kind(JsonNode im) {
        String k = tx(im, "kind");
        return Deliverables.KIND.getOrDefault(k, k);
    }

    private static JsonNode impacts(Session s) {
        return s.trace == null ? Json.arr() : s.trace.path("impacts");
    }

    private static JsonNode ctx(Session s) {
        return s.context == null ? Json.obj() : s.context;
    }

    private static JsonNode sch(Session s) {
        return s.schedule == null ? Json.obj() : s.schedule;
    }

    private static String verdict(JsonNode c) {
        String v = c.path("verdict").asText("");
        return VERDICT.getOrDefault(v, v);
    }

    /** 이 변경요청의 요구사항 — 범위 판정에서 본 것과 영향 범위에서 연결된 것. */
    private static Set<String> requirementIds(Session s) {
        Set<String> ids = new LinkedHashSet<>(Json.strings(s.scope, "requirementIds"));
        ids.addAll(Json.strings(s.artifacts, "requirements"));
        return ids;
    }

    /** 시험 항목 번호 → 그 항목을 확인한 테스트케이스. */
    private static Map<String, List<JsonNode>> byItem(List<JsonNode> cases) {
        Map<String, List<JsonNode>> m = new LinkedHashMap<>();
        for (JsonNode c : cases) {
            for (JsonNode k : c.path("covers")) {
                m.computeIfAbsent(k.asText(), x -> new ArrayList<>()).add(c);
            }
        }
        return m;
    }

    private static String caseList(List<JsonNode> cs) {
        if (cs == null || cs.isEmpty()) {
            return "미수행";
        }
        List<String> out = new ArrayList<>();
        cs.forEach(c -> out.add(c.path("id").asText() + " (" + verdict(c) + ")"));
        return String.join("\n", out);
    }

    /** 시험 항목 하나의 결과 — 확인한 테스트케이스가 모두 성공이어야 성공. 안 했으면 [수행 후 기재]. */
    private static String itemResult(List<JsonNode> cs) {
        if (cs == null || cs.isEmpty()) {
            return Doc.AFTER;
        }
        boolean fail = cs.stream().anyMatch(c -> "FAIL".equals(c.path("verdict").asText()));
        boolean hold = cs.stream().anyMatch(c -> "HOLD".equals(c.path("verdict").asText()));
        return fail ? "실패" : hold ? "보류" : "성공";
    }

    /** 시험 기록 한 줄 요약. */
    private static String testSummary(Deliverables dv, Session s) {
        Deliverables.Cases cases = dv.cases(s);
        if (!cases.errors().isEmpty()) {
            return "시험 기록이 검사에 걸려 싣지 않았습니다 (" + cases.errors().size() + "건) — 테스트 탭에서 사유를 확인하세요";
        }
        if (cases.list().isEmpty()) {
            return "시험 기록 없음 (미수행)";
        }
        Map<String, Integer> count = new LinkedHashMap<>();
        cases.list().forEach(c -> count.merge(verdict(c), 1, Integer::sum));
        List<String> parts = new ArrayList<>();
        count.forEach((k, v) -> parts.add(k + " " + v));
        Set<String> all = TestScript.ids(s);
        long covered = byItem(cases.list()).keySet().stream().filter(all::contains).count();
        return "테스트케이스 " + cases.list().size() + "건 (" + String.join(" · ", parts) + ") — 시험 항목 " + all.size() + "건 중 " + covered + "건 확인";
    }

    private static String reviewState(Session s) {
        JsonNode rv = s.review == null ? Json.obj() : s.review;
        return switch (rv.path("status").asText("DRAFT")) {
            case "APPROVED" -> "승인 (" + Deliverables.join(" ", rv.path("reviewer").asText(""), rv.path("at").asText("")) + ")";
            case "REJECTED" -> "반려";
            default -> "검토 전";
        };
    }

    private static Map<String, JsonNode> designs(Deliverables dv, Session s) {
        return dv.designs == null || s.id == null || s.id.isBlank() ? Map.of() : dv.designs.load(s.id);
    }

    private static String risk(Session s) {
        return s.risk.path("level").asText("") + (s.risk.has("score") ? " (" + s.risk.path("score").asInt() + "점)" : "");
    }

    private static String effort(Session s) {
        return s.effort.has("min") ? s.effort.path("min").asText() + " ~ " + s.effort.path("max").asText() + " MD (참고)" : "";
    }

    private static String release(Session s) {
        return Deliverables.range(sch(s).path("releaseMin").asText(""), sch(s).path("releaseMax").asText(""));
    }

    private static boolean isDb(JsonNode im) {
        String k = tx(im, "kind");
        return "TABLE".equals(k) || "SQL".equals(k);
    }

    // ---------------------------------------------------------------- 요구사항 추적표

    /** 이 대상이 기준선 추적표에서 어느 요구사항에 달려 있는가 — 이 변경요청의 요구사항 안에서. 못 찾으면 빈 목록. */
    private static List<String> requirementsOf(Deliverables dv, JsonNode im, Set<String> crReqs) {
        String target = tx(im, "target");
        String pgm = dv.index.pathToProgram.get(target);
        List<String> out = new ArrayList<>();
        ArtifactIndex.Screen sc = dv.index.screens.get(target);
        if (sc != null && crReqs.contains(sc.requirementId())) {
            out.add(sc.requirementId());
        }
        for (ArtifactIndex.RtmRow r : dv.index.rtm.values()) {
            boolean hit = r.screens().contains(target) || (pgm != null && r.programs().contains(pgm));
            if (hit && crReqs.contains(r.requirementId()) && !out.contains(r.requirementId())) {
                out.add(r.requirementId());
            }
        }
        return out;
    }

    private static Doc rtm(Deliverables dv, Session s) {
        Doc d = dv.cover(s, RTM);
        Set<String> crReqs = requirementIds(s);
        Map<String, JsonNode> notes = designs(dv, s);
        Deliverables.Cases cases = dv.cases(s);
        Map<String, List<JsonNode>> covered = byItem(cases.list());

        Doc.Section tr = d.section("trace", "1. 요구사항 → 설계 → 시험");
        tr.text("고칠 곳마다 한 줄입니다. 요구사항은 프로젝트 기준선 추적표에서 그 대상이 달려 있는 것을 찾아 적었고, 찾지 못한 대상은 이 변경요청의 요구사항 전체에 이었습니다 (그렇게 이은 줄은 '연결 근거'에 적혀 있습니다).");
        Doc.Table t = tr.table("trace", "").columns("reqId", "요구사항 ID", "link", "연결 근거", "designId", "설계 번호", "kind", "구분", "target", "대상",
                "designed", "설계", "testId", "단위 시험", "cases", "수행한 테스트케이스", "result", "시험 결과");
        List<String> noDesign = new ArrayList<>();
        List<String> noTest = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int n = 1;
        for (JsonNode im : impacts(s)) {
            String target = tx(im, "target");
            String ut = TestScript.unitId(n);
            List<String> reqs = requirementsOf(dv, im, crReqs);
            List<JsonNode> cs = covered.get(ut);
            String result = itemResult(cs);
            t.row(reqs.isEmpty() ? (crReqs.isEmpty() ? Doc.TBD : String.join(", ", crReqs)) : String.join(", ", reqs),
                    reqs.isEmpty() ? "변경요청 전체에 연결" : "기준선 추적표", Deliverables.designId(n), kind(im), target,
                    notes.containsKey(target) ? "작성" : "미작성", ut, caseList(cs), result);
            if (!notes.containsKey(target)) {
                noDesign.add(Deliverables.designId(n) + " " + target);
            }
            if (cs == null || cs.isEmpty()) {
                noTest.add(ut + " " + target);
            } else if (!"성공".equals(result)) {
                failed.add(ut + " " + target + " — " + result);
            }
            n++;
        }
        t.empty("고칠 곳 없음");

        Doc.Section bs = d.section("baseline", "2. 요구사항 → 기존 산출물 (기준선 추적표)");
        bs.text("프로젝트 기준선 추적표에서 이 변경요청의 요구사항에 달려 있는 화면·프로그램·테스트케이스입니다. '이번에 고칠 것'은 그 가운데 영향 분석이 고쳐야 한다고 본 것입니다.");
        Doc.Table b = bs.table("baseline", "").columns("reqId", "요구사항 ID", "name", "요구사항명", "screens", "화면", "programs", "프로그램",
                "tcs", "테스트케이스", "touched", "이번에 고칠 것");
        Set<String> touch = new LinkedHashSet<>(Json.strings(s.artifacts, "screens"));
        touch.addAll(Json.strings(s.artifacts, "programs"));
        touch.addAll(Json.strings(s.artifacts, "tcs"));
        for (String id : crReqs) {
            ArtifactIndex.Requirement r = dv.index.requirements.get(id);
            ArtifactIndex.RtmRow row = dv.index.rtm.get(id);
            List<String> all = new ArrayList<>();
            if (row != null) {
                all.addAll(row.screens());
                all.addAll(row.programs());
                all.addAll(row.tcs());
            }
            List<String> hit = all.stream().filter(touch::contains).toList();
            b.row(id, r == null ? "" : r.name(), row == null ? "—" : dash(String.join(", ", row.screens())), row == null ? "—" : dash(String.join(", ", row.programs())),
                    row == null ? "—" : dash(String.join(", ", row.tcs())), row == null ? "기준선 추적표에 없는 요구사항" : dash(String.join(", ", hit)));
        }
        b.empty("관련 요구사항 없음");

        Doc.Section gp = d.section("gaps", "3. 빠진 연결");
        gp.text(cases.errors().isEmpty() ? "설계나 시험이 아직 이어지지 않은 곳입니다. 모두 0 이어야 추적이 끝난 것입니다."
                : "시험 기록이 검사에 걸려 싣지 않았습니다 (" + cases.errors().size() + "건). 아래 시험 건수는 기록이 없는 것으로 셉니다.");
        gp.table("gaps", "").columns("item", "항목", "count", "건수", "detail", "내용")
                .row("설계가 없는 대상", String.valueOf(noDesign.size()), dash(String.join("\n", noDesign)))
                .row("시험하지 않은 대상", String.valueOf(noTest.size()), dash(String.join("\n", noTest)))
                .row("시험이 성공이 아닌 대상", String.valueOf(failed.size()), dash(String.join("\n", failed)));
        return d;
    }

    private static String dash(String v) {
        return v == null || v.isBlank() ? "—" : v;
    }

    // ---------------------------------------------------------------- 프로그램 변경 목록

    private static Doc programs(Deliverables dv, Session s) {
        Doc d = dv.cover(s, PROGRAMS);
        Doc.Section pl = d.section("plan", "1. 변경 대상");
        pl.text("'변경 내용 (계획)'까지는 영향 분석 결과입니다. 실제로 바꾼 내역은 형상관리(커밋) 기록을 보고 적습니다 — 리플은 소스 저장소의 변경 이력을 읽지 않습니다.");
        Doc.Table t = pl.table("programs", "").columns("seq", "번호", "kind", "구분", "pgmId", "프로그램 ID", "target", "대상", "isNew", "신규·수정",
                "change", "변경 내용 (계획)", "actual", "실제 변경", "by", "변경자", "date", "변경일");
        int n = 1;
        for (JsonNode im : impacts(s)) {
            String target = tx(im, "target");
            t.row(String.valueOf(n++), kind(im), dash(dv.index.pathToProgram.get(target)), target, im.path("newItem").asBoolean(false) ? "신규" : "수정",
                    tx(im, "change"), Doc.AFTER, Doc.AFTER, Doc.AFTER);
        }
        t.empty("변경 대상 없음");

        Doc.Section bs = d.section("baseline", "2. 프로그램 목록에서 고칠 항목");
        Doc.Table p = bs.table("pgm", "").columns("id", "프로그램 ID", "name", "프로그램명", "type", "유형", "path", "경로");
        for (String id : Json.strings(s.artifacts, "programs")) {
            ArtifactIndex.Program g = dv.index.programs.get(id);
            p.row(id, g == null ? "" : g.name(), g == null ? "" : g.type(), g == null ? "" : g.path());
        }
        p.empty("프로그램 목록에서 고칠 항목 없음");

        Doc.Section ex = d.section("excluded", "3. 건드리지 않는 곳");
        ex.text("영향 추적에서 후보였지만 고치지 않기로 한 곳입니다. 실제 변경 내역에 이 대상이 있으면 분석 범위를 벗어난 것입니다.");
        Doc.Table e = ex.table("excluded", "").columns("target", "대상", "reason", "고치지 않는 사유");
        for (JsonNode x : s.trace == null ? Json.arr() : s.trace.path("excluded")) {
            e.row(tx(x, "target"), tx(x, "reason"));
        }
        e.empty("제외한 곳 없음");
        return d;
    }

    // ---------------------------------------------------------------- 코드 리뷰 결과서

    private static Doc codeReview(Deliverables dv, Session s) {
        Doc d = dv.cover(s, CODE_REVIEW);
        Map<String, JsonNode> notes = designs(dv, s);
        Doc.Section ov = d.section("overview", "1. 리뷰 개요");
        ov.table("summary", "").columns("item", "항목", "content", "내용")
                .row("리뷰 대상", impacts(s).size() + "곳")
                .row("리뷰어", Doc.TBD)
                .row("리뷰 일자", Doc.AFTER)
                .row("종합 판정 (승인·조건부 승인·재작업)", Doc.AFTER);

        Doc.Section it = d.section("items", "2. 대상별 리뷰");
        it.text("대상과 변경 내용은 분석 결과, 설계는 올려 둔 것입니다. 리뷰 결과는 리뷰어가 적습니다. 리플은 코드를 리뷰하지 않습니다.");
        Doc.Table t = it.table("items", "").columns("seq", "번호", "target", "대상", "change", "변경 내용", "design", "설계 (바꿀 내용)",
                "match", "설계대로 구현했는가", "finding", "지적 사항", "action", "조치");
        int n = 1;
        for (JsonNode im : impacts(s)) {
            JsonNode note = notes.get(tx(im, "target"));
            t.row(Deliverables.designId(n++), tx(im, "target"), tx(im, "change"), note == null ? "설계 미작성" : note.path("toBe").asText(), Doc.AFTER, Doc.AFTER, Doc.AFTER);
        }
        t.empty("리뷰 대상 없음");

        Doc.Section ck = d.section("checks", "3. 함께 볼 것");
        Doc.Table c = ck.table("checks", "").columns("kind", "구분", "item", "확인할 내용", "result", "결과");
        for (JsonNode x : s.trace == null ? Json.arr() : s.trace.path("excluded")) {
            c.row("범위 밖 변경", tx(x, "target") + " 을(를) 건드리지 않았는가 — " + tx(x, "reason"), Doc.AFTER);
        }
        for (JsonNode g : s.improve == null ? Json.arr() : s.improve.path("suggestions")) {
            c.row("개선 의견", Deliverables.join(" — ", g.path("title").asText(""), g.path("detail").asText("")), Doc.AFTER);
        }
        for (JsonNode w : s.coherence == null ? Json.arr() : s.coherence.path("warnings")) {
            c.row("정합성 경고", w.path("message").asText(), Doc.AFTER);
        }
        for (JsonNode x : ctx(s).path("incidents")) {
            c.row("과거 장애 교훈", Deliverables.join(" — ", x.path("title").asText(""), x.path("lesson").asText("")), Doc.AFTER);
        }
        c.empty("함께 볼 항목 없음");
        return d;
    }

    // ---------------------------------------------------------------- 배포 요청서

    private static Doc deploy(Deliverables dv, Session s) {
        Doc d = dv.cover(s, DEPLOY);
        Map<String, JsonNode> notes = designs(dv, s);
        JsonNode sc = sch(s);
        String downNote = s.infra == null ? "" : s.infra.path("downtime").path("note").asText("");

        Doc.Section rq = d.section("request", "1. 배포 요청");
        rq.table("request", "").columns("item", "항목", "content", "내용")
                .row("배포 예정일", release(s))
                .row("작업 시간대", sc.path("windowLabel").asText(""))
                .row("긴급 변경 여부", sc.path("emergency").asBoolean(false) ? "긴급 변경" : "정기 변경")
                .row("서비스 중단", downNote.isBlank() ? Doc.TBD : downNote)
                .row("배포 요청자", Doc.TBD)
                .row("배포 승인자", Doc.TBD);

        Doc.Section tg = d.section("targets", "2. 배포 대상");
        Doc.Table it = tg.table("items", "변경 항목").columns("seq", "번호", "kind", "구분", "target", "대상", "change", "변경 내용", "isNew", "신규·수정");
        int n = 1;
        for (JsonNode im : impacts(s)) {
            it.row(String.valueOf(n++), kind(im), tx(im, "target"), tx(im, "change"), im.path("newItem").asBoolean(false) ? "신규" : "수정");
        }
        it.empty("변경 항목 없음");
        Doc.Table sv = tg.table("servers", "서버별 작업").columns("order", "순서", "server", "서버", "env", "환경", "action", "작업", "method", "작업 방식");
        int order = 1;
        for (JsonNode x : s.infra == null ? Json.arr() : s.infra.path("servers")) {
            sv.row(String.valueOf(order++), x.path("id").asText(), x.path("env").asText(), x.path("actionLabel").asText(), x.path("method").asText());
        }
        sv.empty("서버 작업 없음 (앱 배포만)");

        Doc.Section cl = d.section("checklist", "3. 배포 전 체크리스트");
        cl.text("'현재 상태'는 리플이 가진 기록에서 읽은 사실입니다. '확인'은 배포 책임자가 직접 보고 적습니다.");
        long designed = 0;
        boolean db = false;
        for (JsonNode im : impacts(s)) {
            designed += notes.containsKey(tx(im, "target")) ? 1 : 0;
            db |= isDb(im);
        }
        cl.table("checklist", "").columns("seq", "번호", "item", "확인 항목", "status", "현재 상태", "check", "확인")
                .row("1", "담당자 검토·승인", reviewState(s), Doc.TBD)
                .row("2", "설계 작성", "대상 " + impacts(s).size() + "곳 중 " + designed + "곳 작성", Doc.TBD)
                .row("3", "단위·통합 시험", testSummary(dv, s), Doc.TBD)
                .row("4", "회귀 시험 대상", Json.strings(s.artifacts, "regressionTcs").size() + "건 — 반영 후 수행", Doc.TBD)
                .row("5", "작업 전 백업", db ? "DB 변경이 포함됩니다 (테이블·SQL)" : "분석 기준 DB 변경 없음", Doc.TBD)
                .row("6", "되돌리기 계획", "전환계획서 6장에 적습니다", Doc.TBD)
                .row("7", "외부 연계 사전 통보", ctx(s).path("interfaces").size() + "건", Doc.TBD)
                .row("8", "시간이 겹칠 수 있는 배치", ctx(s).path("batches").size() + "건", Doc.TBD);

        Doc.Section af = d.section("after", "4. 배포 결과");
        af.table("after", "").columns("item", "항목", "content", "내용")
                .row("실제 배포 일시", Doc.AFTER)
                .row("배포 결과 (정상·되돌림)", Doc.AFTER)
                .row("반영 후 확인", Doc.AFTER)
                .row("특이 사항", Doc.AFTER);
        return d;
    }

    // ---------------------------------------------------------------- 데이터 전환 결과서

    private static Doc dataMigration(Deliverables dv, Session s) {
        Doc d = dv.cover(s, DATA);
        List<JsonNode> db = new ArrayList<>();
        impacts(s).forEach(im -> {
            if (isDb(im)) {
                db.add(im);
            }
        });
        Doc.Section tg = d.section("targets", "1. 전환 대상");
        tg.text(db.isEmpty() ? "영향 분석 기준으로 테이블·SQL 변경이 없어 데이터 전환 대상이 없습니다. 분석에 잡히지 않은 데이터 작업(코드값 일괄 변경 등)이 있으면 직접 적으세요."
                : "영향 분석에서 테이블·SQL 변경으로 잡힌 대상입니다. 전환 방법은 작업자가 정합니다.");
        Doc.Table t = tg.table("targets", "").columns("seq", "번호", "kind", "구분", "target", "대상", "change", "변경 내용", "columns", "현행 컬럼", "method", "전환 방법");
        int n = 1;
        for (JsonNode im : db) {
            String target = tx(im, "target");
            t.row(String.valueOf(n++), kind(im), target, tx(im, "change"),
                    dv.index.tables.containsKey(target) ? String.join(", ", dv.index.tables.get(target)) : "—", Doc.TBD);
        }
        t.empty("데이터 전환 대상 없음");

        Doc.Section rs = d.section("result", "2. 전환 결과");
        Doc.Table r = rs.table("result", "").columns("target", "대상", "before", "전환 전 건수", "after", "전환 후 건수", "verify", "검증 방법", "result", "결과");
        for (JsonNode im : db) {
            r.row(tx(im, "target"), Doc.AFTER, Doc.AFTER, Doc.TBD, Doc.AFTER);
        }
        r.empty("데이터 전환 대상 없음");

        Doc.Section rb = d.section("rollback", "3. 백업과 되돌리기");
        rb.table("rollback", "").columns("item", "항목", "content", "내용")
                .row("백업 위치", db.isEmpty() ? "해당 없음" : Doc.TBD)
                .row("되돌리기 절차", db.isEmpty() ? "해당 없음" : Doc.TBD)
                .row("전환 수행자 · 일시", db.isEmpty() ? "해당 없음" : Doc.AFTER);
        return d;
    }

    // ---------------------------------------------------------------- 가동보고서

    private static Doc goLive(Deliverables dv, Session s) {
        Doc d = dv.cover(s, GO_LIVE);
        JsonNode sc = sch(s);
        String downNote = s.infra == null ? "" : s.infra.path("downtime").path("note").asText("");
        Doc.Section ov = d.section("overview", "1. 가동 개요");
        ov.text("계획 값은 분석 결과에서 옮겼습니다. 실제 값은 운영 반영 뒤에 적습니다 — 리플은 운영 반영이 됐는지 알지 못합니다.");
        ov.table("summary", "").columns("item", "항목", "plan", "계획", "actual", "실제")
                .row("운영 반영일", release(s), Doc.AFTER)
                .row("작업 시간대", sc.path("windowLabel").asText(""), Doc.AFTER)
                .row("서비스 중단", dash(downNote), Doc.AFTER)
                .row("작업자", Doc.TBD, Doc.AFTER);

        Doc.Section sp = d.section("scope", "2. 반영 범위");
        Doc.Table t = sp.table("items", "").columns("seq", "번호", "kind", "구분", "target", "대상", "change", "변경 내용", "applied", "반영 결과");
        int n = 1;
        for (JsonNode im : impacts(s)) {
            t.row(String.valueOf(n++), kind(im), tx(im, "target"), tx(im, "change"), Doc.AFTER);
        }
        t.empty("반영 대상 없음");

        Doc.Section ts = d.section("tests", "3. 가동 전 시험 결과");
        ts.text(testSummary(dv, s));
        Doc.Table c = ts.table("tests", "").columns("id", "TC ID", "kind", "구분", "name", "테스트명", "verdict", "결과", "at", "수행");
        for (JsonNode x : dv.cases(s).list()) {
            c.row(x.path("id").asText(), x.path("kind").asText(), x.path("name").asText(), verdict(x),
                    Deliverables.join(" · ", x.path("at").asText(""), x.path("by").asText("")));
        }
        c.empty("시험 기록 없음");

        Doc.Section pc = d.section("postcheck", "4. 가동 후 점검");
        Doc.Table p = pc.table("postcheck", "").columns("id", "TC ID", "name", "TC 명", "result", "결과");
        for (String id : Json.strings(s.artifacts, "regressionTcs")) {
            ArtifactIndex.TestCase tc = dv.index.testCases.get(id);
            p.row(id, tc == null ? "" : tc.name(), Doc.AFTER);
        }
        p.empty("회귀 시험 대상 없음");

        Doc.Section is = d.section("issues", "5. 가동 중·후 이슈");
        is.table("issues", "").columns("seq", "번호", "issue", "내용", "action", "조치", "status", "상태")
                .row("1", Doc.AFTER, Doc.AFTER, Doc.AFTER);

        Doc.Section st = d.section("stabilize", "6. 안정화");
        JsonNode steps = sc.path("steps");
        JsonNode last = steps.size() > 0 ? steps.get(steps.size() - 1) : Json.obj();
        st.table("stabilize", "").columns("item", "항목", "content", "내용")
                .row("안정화 기간 (계획)", dash(Deliverables.range(last.path("fromMin").asText(""), last.path("toMax").asText(""))))
                .row("안정화 종료 판단", Doc.AFTER)
                .row("가동 확인자", Doc.TBD);
        return d;
    }

    // ---------------------------------------------------------------- 매뉴얼 변경분

    private static Doc manual(Deliverables dv, Session s) {
        Doc d = dv.cover(s, MANUAL);
        List<JsonNode> cases = dv.cases(s).list();
        Doc.Section us = d.section("user", "1. 사용자 매뉴얼");
        us.text("바뀌는 화면과 그 내용입니다. 매뉴얼의 어느 쪽을 고칠지는 매뉴얼을 가진 사람이 적습니다 — 리플은 매뉴얼 원본을 읽지 않습니다. 화면 시험에서 찍은 캡처가 있으면 매뉴얼 그림으로 쓸 수 있습니다.");
        Doc.Table t = us.table("screens", "").columns("id", "화면 ID", "name", "화면명", "url", "주소", "change", "바뀌는 내용", "capture", "시험 캡처",
                "where", "매뉴얼 수정 위치");
        Set<String> done = new LinkedHashSet<>();
        for (JsonNode im : impacts(s)) {
            if ("SCREEN".equals(tx(im, "kind"))) {
                String id = tx(im, "target");
                done.add(id);
                screenRow(dv, t, id, tx(im, "change"), cases);
            }
        }
        for (String id : Json.strings(s.artifacts, "screens")) {
            if (done.add(id)) {
                screenRow(dv, t, id, "연결된 화면 — 화면에서 바뀌는 내용 " + Doc.TBD, cases);
            }
        }
        t.empty("바뀌는 화면 없음");

        Doc.Section op = d.section("operator", "2. 운영자 매뉴얼");
        Doc.Table o = op.table("ops", "").columns("kind", "구분", "doc", "문서·대상", "why", "관련 이유", "where", "수정 위치");
        for (String name : Json.strings(s.artifacts, "infraDocs")) {
            o.row("운영 문서", name, "영향 분석에서 고칠 문서로 연결", Doc.TBD);
        }
        for (JsonNode p : ctx(s).path("procedures")) {
            o.row("절차서", Deliverables.join(" ", p.path("docId").asText(""), p.path("title").asText("")), p.path("use").asText(""), Doc.TBD);
        }
        for (JsonNode b : ctx(s).path("batches")) {
            o.row("배치", Deliverables.join(" ", b.path("id").asText(""), b.path("name").asText("")), b.path("why").asText(""), Doc.TBD);
        }
        for (JsonNode f : ctx(s).path("interfaces")) {
            o.row("외부 연계", Deliverables.join(" ", f.path("id").asText(""), f.path("name").asText("")), f.path("why").asText(""), Doc.TBD);
        }
        o.empty("운영자 매뉴얼에서 고칠 곳 없음 (분석 기준)");

        Doc.Section nt = d.section("notice", "3. 사용자 안내");
        nt.table("notice", "").columns("item", "항목", "content", "내용")
                .row("바뀌는 점 (요청 내용)", tx(s.cr, "content"))
                .row("변경 요지 (의도 해석)", Deliverables.gist(s))
                .row("안내 대상", Doc.TBD)
                .row("안내 시점 · 방법", Doc.TBD);
        return d;
    }

    private static void screenRow(Deliverables dv, Doc.Table t, String id, String change, List<JsonNode> cases) {
        ArtifactIndex.Screen sc = dv.index.screens.get(id);
        List<String> caps = new ArrayList<>();
        for (JsonNode c : cases) {
            if (c.path("screen").asText("").startsWith(id)) {
                caps.add(c.path("id").asText());
            }
        }
        t.row(id, sc == null ? "" : sc.name(), sc == null ? "" : sc.url(), change, caps.isEmpty() ? "없음" : String.join(", ", caps), Doc.TBD);
    }

    // ---------------------------------------------------------------- 이슈·리스크 (관리대장, 보고서 공용)

    /** 이슈·확인 사항 줄 — {구분, 내용, 출처, 상태}. 분석·검토·시험 기록에 있는 것만. */
    private static List<String[]> issueRows(Deliverables dv, Session s) {
        List<String[]> rows = new ArrayList<>();
        JsonNode answers = s.review == null ? Json.obj() : s.review.path("answers");
        for (String q : Json.strings(s.intent, "questions")) {
            String a = answers.path(q).asText("");
            rows.add(new String[] {"확인 요청", q, "의도 해석", a.isBlank() ? "미결" : "답변: " + a});
        }
        for (JsonNode w : s.coherence == null ? Json.arr() : s.coherence.path("warnings")) {
            rows.add(new String[] {"정합성 경고", w.path("message").asText(), "분석 정합성 검사 " + w.path("code").asText(""), "확인 전"});
        }
        if (sch(s).path("freezeMoved").asBoolean(false)) {
            rows.add(new String[] {"일정", "변경 동결로 반영일이 밀렸습니다 — " + sch(s).path("freezeNote").asText(""), "일정 계산", "확인 전"});
        }
        Deliverables.Cases cases = dv.cases(s);
        for (JsonNode c : cases.list()) {
            if (!"PASS".equals(c.path("verdict").asText())) {
                rows.add(new String[] {"시험 " + verdict(c), c.path("id").asText() + " " + c.path("name").asText()
                        + (c.path("defectId").asText("").isBlank() ? "" : " (결함 " + c.path("defectId").asText() + ")"), "화면 시험 기록", "조치 전"});
            }
        }
        for (String e : cases.errors()) {
            rows.add(new String[] {"시험 기록 오류", e, "시험 기록 검사", "조치 전"});
        }
        for (JsonNode x : ctx(s).path("incidents")) {
            rows.add(new String[] {"과거 장애 교훈", Deliverables.join(" — ", x.path("title").asText(""), x.path("lesson").asText("")),
                    Deliverables.join(" ", x.path("docId").asText(""), x.path("evidence").asText("")), "확인 전"});
        }
        return rows;
    }

    private static Doc issues(Deliverables dv, Session s) {
        Doc d = dv.cover(s, ISSUES);
        Doc.Section rk = d.section("risks", "1. 리스크");
        rk.text("위험도 " + dash(risk(s)) + ". 점수가 있는 요인만 적었습니다. 대응 방안은 담당자가 정합니다.");
        Doc.Table r = rk.table("risks", "").columns("seq", "번호", "factor", "위험 요인", "score", "점수", "basis", "근거", "action", "대응 방안", "owner", "담당");
        int n = 1;
        for (JsonNode f : s.risk.path("factors")) {
            if (f.path("score").asInt() > 0) {
                r.row(String.valueOf(n++), f.path("name").asText(), String.valueOf(f.path("score").asInt()), f.path("basis").asText(), Doc.TBD, Doc.TBD);
            }
        }
        r.empty("점수가 있는 위험 요인 없음");

        Doc.Section is = d.section("issues", "2. 이슈·확인 사항");
        is.text("분석·검토·시험 기록에서 나온 것만 적었습니다. 회의에서 나온 이슈는 리플이 알지 못합니다 — 직접 줄을 더하세요.");
        Doc.Table t = is.table("issues", "").columns("seq", "번호", "kind", "구분", "item", "내용", "source", "출처", "status", "상태", "owner", "담당", "due", "기한");
        n = 1;
        for (String[] x : issueRows(dv, s)) {
            t.row(String.valueOf(n++), x[0], x[1], x[2], x[3], Doc.TBD, Doc.TBD);
        }
        t.empty("기록에서 나온 이슈 없음");
        return d;
    }

    // ---------------------------------------------------------------- 완료 보고서 · 중간 보고서

    /** 남은 일 — {구분, 내용}. 기록에서 읽을 수 있는 것만. */
    private static List<String[]> openItems(Deliverables dv, Session s) {
        List<String[]> rows = new ArrayList<>();
        Map<String, JsonNode> notes = designs(dv, s);
        String status = s.review == null ? "DRAFT" : s.review.path("status").asText("DRAFT");
        if (!"APPROVED".equals(status)) {
            rows.add(new String[] {"검토·승인", "담당자 검토·승인 — 현재 " + reviewState(s)});
        }
        int n = 1;
        List<String> noDesign = new ArrayList<>();
        for (JsonNode im : impacts(s)) {
            if (!notes.containsKey(tx(im, "target"))) {
                noDesign.add(Deliverables.designId(n) + " " + tx(im, "target"));
            }
            n++;
        }
        if (!noDesign.isEmpty()) {
            rows.add(new String[] {"설계", "설계 미작성 " + noDesign.size() + "곳\n" + String.join("\n", noDesign)});
        }
        Deliverables.Cases cases = dv.cases(s);
        Set<String> covered = byItem(cases.list()).keySet();
        List<String> untested = TestScript.ids(s).stream().filter(id -> !covered.contains(id)).toList();
        if (!untested.isEmpty()) {
            rows.add(new String[] {"시험", "시험으로 확인하지 않은 항목 " + untested.size() + "건 (" + String.join(", ", untested) + ")"});
        }
        for (String[] x : issueRows(dv, s)) {
            if (x[3].equals("미결") || x[0].startsWith("시험 ")) {
                rows.add(new String[] {x[0], x[1]});
            }
        }
        return rows;
    }

    private static Doc completion(Deliverables dv, Session s) {
        Doc d = dv.cover(s, COMPLETION);
        Map<String, JsonNode> notes = designs(dv, s);
        String decision = Deliverables.scopeDecision(s);
        Doc.Section ov = d.section("overview", "1. 개요");
        ov.table("summary", "").columns("item", "항목", "content", "내용")
                .row("요청 내용", tx(s.cr, "content"))
                .row("요청 사유", tx(s.cr, "reason"))
                .row("범위 판정", Deliverables.SCOPE.getOrDefault(decision, decision))
                .row("위험도", risk(s))
                .row("검토 상태", reviewState(s));

        Doc.Section wk = d.section("work", "2. 수행 내역");
        wk.text("'계획'은 분석 결과, '실적'은 리플이 가진 기록(설계·시험)에서 읽은 것입니다. 기록이 없는 실적은 일이 끝난 뒤 적습니다.");
        long designed = 0;
        for (JsonNode im : impacts(s)) {
            designed += notes.containsKey(tx(im, "target")) ? 1 : 0;
        }
        wk.table("work", "").columns("item", "항목", "plan", "계획", "actual", "실적")
                .row("변경 대상", impacts(s).size() + "곳", Doc.AFTER)
                .row("설계", impacts(s).size() + "곳", designed + "곳 작성")
                .row("단위·통합 시험", "시험 항목 " + TestScript.ids(s).size() + "건", testSummary(dv, s))
                .row("회귀 시험", Json.strings(s.artifacts, "regressionTcs").size() + "건", Doc.AFTER)
                .row("공수", effort(s), Doc.AFTER)
                .row("운영 반영", release(s), Doc.AFTER);

        Doc.Section dl = d.section("deliverables", "3. 산출물");
        Doc.Table t = dl.table("deliverables", "").columns("name", "산출물", "state", "상태");
        for (String type : List.of(Deliverables.REQUIREMENTS, Deliverables.DESIGN, Deliverables.TEST, Deliverables.CUTOVER)) {
            Doc x = dv.raw(s, type);
            t.row(Deliverables.nameOf(type), x.countTbd() == 0 ? "작성" : "초안 — 사람이 채울 칸 " + x.countTbd());
        }
        t.row("단위·통합 테스트 결과서", dv.cases(s).list().isEmpty() ? "시험 기록 없음" : "시험 기록 " + dv.cases(s).list().size() + "건");
        t.row("검수 확인서", "고객이 서명하는 문서 — " + Doc.TBD);

        Doc.Section op = d.section("open", "4. 남은 일");
        Doc.Table o = op.table("open", "").columns("seq", "번호", "kind", "구분", "item", "내용");
        int n = 1;
        for (String[] x : openItems(dv, s)) {
            o.row(String.valueOf(n++), x[0], x[1]);
        }
        o.empty("기록 기준으로 남은 일 없음");

        Doc.Section sg = d.section("sign", "5. 확인");
        sg.table("sign", "").columns("role", "역할", "name", "이름", "date", "확인일")
                .row("수행 책임자", Doc.TBD, Doc.AFTER)
                .row("고객 담당자", Doc.TBD, Doc.AFTER);
        return d;
    }

    private static Doc progress(Deliverables dv, Session s) {
        Doc d = dv.cover(s, PROGRESS);
        Map<String, JsonNode> notes = designs(dv, s);
        long designed = 0;
        for (JsonNode im : impacts(s)) {
            designed += notes.containsKey(tx(im, "target")) ? 1 : 0;
        }
        Doc.Section st = d.section("status", "1. 진행 현황");
        st.text("리플이 가진 기록(분석·검토·설계·시험)으로 본 현황입니다. 개발 진행률처럼 기록에 없는 것은 담당자가 적습니다.");
        st.table("report", "보고").columns("item", "항목", "content", "내용")
                .row("보고 기준일", Doc.TBD)
                .row("보고자", Doc.TBD);
        st.table("status", "단계별 상태").columns("stage", "단계", "state", "상태", "detail", "내용")
                .row("요청·분석", "완료", Deliverables.join(" · ", "분석 번호 " + s.id, s.completedAt == null ? "" : "완료 " + s.completedAt))
                .row("검토·승인", reviewState(s), "범위 판정 " + Deliverables.SCOPE.getOrDefault(Deliverables.scopeDecision(s), Deliverables.scopeDecision(s)) + " · 위험도 " + risk(s))
                .row("설계", impacts(s).size() == 0 ? "대상 없음" : designed == impacts(s).size() ? "완료" : designed == 0 ? "시작 전" : "진행 중",
                        "대상 " + impacts(s).size() + "곳 중 " + designed + "곳 작성")
                .row("개발", Doc.TBD, "리플은 구현 진행 상황을 알지 못합니다")
                .row("시험", dv.cases(s).list().isEmpty() ? "시작 전" : "기록 있음", testSummary(dv, s))
                .row("이행", Doc.TBD, "운영 반영 예정 " + dash(release(s)));

        Doc.Section is = d.section("issues", "2. 이슈·확인 필요");
        Doc.Table t = is.table("issues", "").columns("seq", "번호", "kind", "구분", "item", "내용", "status", "상태");
        int n = 1;
        for (String[] x : issueRows(dv, s)) {
            t.row(String.valueOf(n++), x[0], x[1], x[3]);
        }
        t.empty("기록에서 나온 이슈 없음");

        Doc.Section nx = d.section("next", "3. 다음 할 일");
        Doc.Table o = nx.table("next", "").columns("seq", "번호", "kind", "구분", "item", "내용", "owner", "담당", "due", "기한");
        n = 1;
        for (String[] x : openItems(dv, s)) {
            o.row(String.valueOf(n++), x[0], x[1], Doc.TBD, Doc.TBD);
        }
        o.empty("기록 기준으로 남은 일 없음");
        return d;
    }
}
