package com.ripple.deliverable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.RippleEngine;
import com.ripple.engine.Session;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 변경요청 하나의 산출물 목록 — 단계(요청·승인 → 분석 → 설계 → 개발 → 테스트 → 이행 → 종료 → 관리)별로,
 * 리플이 지금 무엇을 만들 수 있고 무엇이 더 필요하며 무엇은 못 만드는지를 있는 그대로 알려 준다.
 *
 * 상태
 *  - ready : 지금 내려받을 수 있다
 *  - input : 리플이 만들지만 사람·AI 가 먼저 올려야 하는 것이 있다 (설계 내용, 시험 기록)
 *  - view  : 파일이 아니라 화면에 있다 (영향도 분석서, 공수)
 *  - none  : 리플이 아직 만들지 못한다
 *  - human : 사람이 서명·결정하는 문서라 리플이 만들지 않는다
 */
public final class Catalog {
    private Catalog() {
    }

    /** 시험 도구 묶음의 기본 자리 — `ripple test-kit` 이 --out 없이 쓰는 폴더. */
    public static Path kitDir(RippleEngine engine, Session s) {
        return engine.workDir.resolve("screen-test").resolve(s.id);
    }

    public static ObjectNode build(RippleEngine engine, Session s) {
        Deliverables dv = new Deliverables(engine.spec, engine.index(), new EvidenceStore(engine.workDir)).designs(new DesignStore(engine.workDir));
        Set<String> available = s.isComplete() ? new LinkedHashSet<>(dv.available(s)) : Set.of();
        TemplateRegistry reg = TemplateRegistry.load(engine.spec.root);
        Map<String, String> templates = reg.entries();
        ObjectNode test = tests(engine, s, reg);
        boolean records = test.path("cases").size() > 0;

        ObjectNode o = Json.obj();
        o.put("complete", s.isComplete());
        ArrayNode f = o.putArray("formats");
        DocRenderer.FORMATS.forEach(f::add);
        ArrayNode stages = o.putArray("stages");

        ArrayNode st = stage(stages, "요청·승인");
        item(st, "변경요청서", "view", "접수한 요청 내용 그대로입니다", "summary");
        item(st, "영향도 분석서", s.isComplete() ? "view" : "input", s.isComplete() ? "고객 보고서 · 근거 자료" : "분석이 끝나야 나옵니다", "report");
        item(st, "공수 산정서 (견적)", s.isComplete() ? "view" : "input", s.isComplete() ? "비용·일정 탭 — 참고 소요이며 견적 확정은 담당자가 합니다" : "분석이 끝나야 나옵니다", "cost");
        item(st, "변경 승인서 / CCB 회의록", "human", "변경통제위원회가 결정·서명하는 문서입니다", null);

        st = stage(stages, "분석");
        doc(st, dv, s, Deliverables.REQUIREMENTS, available, templates, null);
        doc(st, dv, s, ProjectDocs.RTM, available, templates, null);

        st = stage(stages, "설계");
        doc(st, dv, s, Deliverables.DESIGN, available, templates, "설계 내용(현행 → 변경)을 먼저 올려야 합니다 — ripple design");

        st = stage(stages, "개발");
        doc(st, dv, s, ProjectDocs.PROGRAMS, available, templates, null);
        doc(st, dv, s, ProjectDocs.CODE_REVIEW, available, templates, null);

        st = stage(stages, "테스트");
        doc(st, dv, s, Deliverables.TEST, available, templates, null);
        ObjectNode tr = item(st, "단위·통합 테스트 결과서", records ? "ready" : "input",
                records ? "시험 기록 " + test.path("cases").size() + "건 — 테스트 탭에서 내려받습니다" : "구현 뒤 화면 시험을 돌려야 합니다 — 테스트 탭", "tests");
        if (templates.containsKey(Deliverables.TEST_RESULT)) {
            tr.put("template", templates.get(Deliverables.TEST_RESULT));
        }
        item(st, "사용자 인수 테스트(UAT) 결과서 / 확인서", "human", "고객이 수행하고 서명하는 문서입니다", null);

        st = stage(stages, "이행");
        doc(st, dv, s, Deliverables.CUTOVER, available, templates, null);
        doc(st, dv, s, ProjectDocs.DEPLOY, available, templates, null);
        doc(st, dv, s, ProjectDocs.DATA, available, templates, null);

        st = stage(stages, "종료");
        doc(st, dv, s, ProjectDocs.GO_LIVE, available, templates, null);
        doc(st, dv, s, ProjectDocs.MANUAL, available, templates, null);
        doc(st, dv, s, ProjectDocs.COMPLETION, available, templates, null);
        item(st, "검수 확인서", "human", "고객이 서명하는 문서입니다", null);

        st = stage(stages, "관리");
        doc(st, dv, s, ProjectDocs.PROGRESS, available, templates, null);
        doc(st, dv, s, ProjectDocs.ISSUES, available, templates, null);
        item(st, "회의록", "human", "회의에서 오간 말은 리플이 알지 못합니다 — 사람이 씁니다", null);

        o.set("test", test);
        return o;
    }

    private static ArrayNode stage(ArrayNode stages, String name) {
        ObjectNode s = stages.addObject();
        s.put("stage", name);
        return s.putArray("items");
    }

    private static ObjectNode item(ArrayNode items, String name, String state, String note, String link) {
        ObjectNode x = items.addObject();
        x.put("name", name);
        x.put("state", state);
        x.put("note", note);
        if (link != null) {
            x.put("link", link);
        }
        return x;
    }

    /** 리플이 문서로 만드는 산출물 한 줄. */
    private static void doc(ArrayNode items, Deliverables dv, Session s, String type, Set<String> available, Map<String, String> templates, String need) {
        String name = Deliverables.nameOf(type);
        if (!s.isComplete()) {
            item(items, name, "input", "분석이 끝나야 나옵니다", null).put("type", type);
            return;
        }
        if (!available.contains(type)) {
            item(items, name, "input", need == null ? "아직 만들 수 없습니다" : need, null).put("type", type);
            return;
        }
        Doc d = dv.build(s, type);
        ObjectNode x = item(items, name, "ready", "사람이 채울 칸 " + d.countTbd() + (d.countAfter() > 0 ? " · 작업 뒤 적을 칸 " + d.countAfter() : ""), null);
        x.put("type", type);
        if (templates.containsKey(type)) {
            x.put("template", templates.get(type));
        }
    }

    /** 테스트 탭 — 시험 항목, 시험 기록, 무엇이 더 필요한지. */
    static ObjectNode tests(RippleEngine engine, Session s, TemplateRegistry reg) {
        ObjectNode t = Json.obj();
        Path kit = kitDir(engine, s);
        Path run = kit.resolve("run");
        t.put("kitDir", kit.toString());
        t.put("kitReady", Files.exists(kit.resolve(TestKit.SPEC)));
        ArrayNode items = t.putArray("items");
        ArrayNode cases = t.putArray("cases");
        ArrayNode errors = t.putArray("errors");
        if (!s.isComplete()) {
            t.put("note", "분석이 끝나야 시험 항목이 정해집니다");
            return t;
        }
        Set<String> ids = TestScript.ids(s);
        Set<String> covered = new LinkedHashSet<>();
        if (Files.isDirectory(run.resolve("cases"))) {
            List<String> errs = new ArrayList<>();
            for (JsonNode c : TestRunFiller.loadCases(run, ids, errs)) {
                ObjectNode x = cases.addObject();
                x.put("id", c.path("id").asText());
                x.put("kind", c.path("kind").asText());
                x.put("name", c.path("name").asText());
                x.put("verdict", c.path("verdict").asText());
                x.put("steps", c.path("steps").size());
                x.put("at", c.path("at").asText(""));
                x.put("by", c.path("by").asText(""));
                ArrayNode cv = x.putArray("covers");
                c.path("covers").forEach(k -> {
                    cv.add(k.asText());
                    covered.add(k.asText());
                });
            }
            errs.forEach(errors::add);
        }
        TestKit.items(s, engine.index()).forEach((id, d) -> items.addObject().put("id", id).put("desc", d).put("covered", covered.contains(id)));
        Path tpl = reg.fileFor(Deliverables.TEST_RESULT);
        t.put("template", tpl == null ? "" : tpl.getFileName().toString());
        t.put("canExport", cases.size() > 0 && errors.isEmpty() && tpl != null);
        t.put("prompt", "리플 분석 " + s.id + " (" + s.crId + ") 의 단위·통합 테스트를 해 줘. ripple-deliverables 스킬의 C 절차대로: "
                + "ripple test-kit " + s.id + " 로 시험 도구를 받고, 화면을 읽어 cases.spec.ts 에 테스트케이스를 적고, 떠 있는 앱(주소: <앱 주소>)에 Playwright 로 돌린 뒤, "
                + "실패가 있으면 원인을 가려 알려 줘. 기대 결과는 요청서와 설계에서 가져오고, 통과시키려고 바꾸지 마.");
        return t;
    }
}
