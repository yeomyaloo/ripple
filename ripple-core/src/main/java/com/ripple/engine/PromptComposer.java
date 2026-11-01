package com.ripple.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.harness.PrecedentFinder;
import com.ripple.index.ArtifactIndex;
import com.ripple.knowledge.KnowledgeIndex;
import com.ripple.knowledge.Tokenizer;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 단계 지시문 자동 조립 — 고정 지시문(ripple-spec/prompts) + 이번 CR 에 맞는 맥락을 하네스가 붙인다.
 * 사용자가 프롬프트를 쓰지 않아도, AI 가 도구를 여러 번 부르지 않아도 필요한 재료가 처음부터 들어 있다.
 * 결정론: 같은 세션 상태 → 같은 지시문. 조립 결과는 세션(prompts)에 남겨 화면에서 그대로 보여 준다.
 */
public final class PromptComposer {
    private static final int MAX_CANDIDATES = 20;
    private static final int MAX_REQUIREMENTS = 8;

    private final RippleEngine engine;

    public PromptComposer(RippleEngine engine) {
        this.engine = engine;
    }

    public String compose(String phase, Session s) {
        String base = engine.spec.promptFor(phase);
        StringBuilder ctx = new StringBuilder();
        switch (phase) {
            case "INTENT" -> intent(s, ctx);
            case "TRACE" -> trace(s, ctx);
            case "SCOPE" -> scope(s, ctx);
            case "IMPROVE" -> improve(s, ctx);
            default -> {
            }
        }
        rejections(phase, s, ctx);
        if (ctx.length() == 0) {
            return base;
        }
        return base.strip() + "\n\n---\n## 이번 CR 맥락 (하네스가 자동 조립 · " + s.crId + ")\n" + ctx;
    }

    // ------------------------------------------------------------------ 단계별

    private void intent(Session s, StringBuilder b) {
        b.append("\n### 요청서\n");
        b.append("- 제목: ").append(Json.text(s.cr, "title")).append('\n');
        b.append("- 내용: ").append(Json.text(s.cr, "content")).append('\n');
        if (s.cr.path("draft").asBoolean(false)) {
            b.append("- 이 요청서는 사용자의 자유 문장으로 하네스가 만든 **초안**입니다. 비어 있는 칸: ")
                    .append(String.join(", ", Json.strings(s.cr, "missingFields")))
                    .append(" → 분석에 필요하면 `questions` 에 확인 사항으로 남기세요 (지어내지 말 것)\n");
        }
        List<KnowledgeIndex.Hit> terms = engine.knowledge().search(crText(s), "glossary", 5);
        if (!terms.isEmpty()) {
            b.append("\n### 업무 용어 → 코드 용어 (용어집 검색 결과 — `keywords` 에 코드 용어도 넣으세요)\n");
            for (KnowledgeIndex.Hit h : terms) {
                b.append("- **").append(h.doc().title).append("**: ").append(String.join(", ", h.doc().strings("codeTokens")));
                List<String> screens = h.doc().strings("screens");
                if (!screens.isEmpty()) {
                    b.append(" · 화면 ").append(String.join(", ", screens));
                }
                b.append(" (`").append(h.doc().path).append("`)\n");
            }
        }
        List<com.ripple.infra.InfraIndex.Component> comps = engine.infra().componentsMatching(crText(s));
        if (!comps.isEmpty()) {
            b.append("\n### 운영 환경 구성요소 (요청서 낱말과 맞는 것 — `infraComponents` 는 이 ID 중에서, 더 보려면 `ripple_get_infra`)\n");
            for (com.ripple.infra.InfraIndex.Component c : comps) {
                b.append("- `").append(c.id()).append("` ").append(c.name()).append(' ').append(c.version()).append(" · 지원 종료 ")
                        .append(c.eos()).append(c.appCoupled() ? " · 앱 결합" : "").append(" · 설치 서버 ")
                        .append(engine.infra().serversWith(c.id(), List.of()).size()).append("대\n");
            }
            b.append("인프라·보안 요청이면 `environments`(DEV·STG·PRD)와 `severity`(요청서에 있을 때만)도 채우세요.\n");
        }
        java.util.regex.Matcher cve = java.util.regex.Pattern.compile("CVE-\\d{4}-\\d{3,}").matcher(crText(s));
        while (cve.find()) {
            for (com.ripple.knowledge.KnowledgeDoc d : engine.knowledge().indexed()) {
                if ("security".equals(d.type) && cve.group().equals(String.valueOf(d.meta.get("cve")))) {
                    b.append("\n### 취약점 공지 (등록 문서 ").append(d.id).append(")\n- ").append(cve.group()).append(" → 구성요소 `")
                            .append(d.meta.get("component")).append("` 영향 ").append(d.meta.get("affectedFrom")).append(" ~ ")
                            .append(d.meta.get("affectedTo")).append(", 해결 ").append(d.meta.get("fixedIn"))
                            .append(" — `infraComponents`·`cves`·`targetVersion` 에 반영 (`").append(d.path).append("`)\n");
                }
            }
        }
        b.append("\n### 허용 변경유형 (`changeTypes` 는 이 중에서만)\n");
        Map<String, Object> types = Yaml.map(engine.spec.taxonomy, "changeTypes");
        types.forEach((k, v) -> b.append("- `").append(k).append("` ").append(v).append('\n'));
        List<KnowledgeIndex.Hit> prec = engine.knowledge().similarCrs(crText(s), List.of(), 2);
        if (!prec.isEmpty()) {
            b.append("\n### 비슷한 과거 CR 의 변경유형 (참고)\n");
            for (KnowledgeIndex.Hit h : prec) {
                b.append("- ").append(h.doc().id).append(' ').append(h.doc().title).append(" → ")
                        .append(h.doc().strings("changeTypes")).append('\n');
            }
        }
    }

    private void trace(Session s, StringBuilder b) {
        if (s.candidates == null || s.candidates.size() == 0) {
            return;
        }
        int enforced = 0;
        for (JsonNode c : s.candidates) {
            enforced += c.path("enforced").asBoolean() ? 1 : 0;
        }
        b.append("\n### 정적 분석 그래프 후보 ").append(s.candidates.size()).append("건 (필수 ").append(enforced).append("건)\n");
        b.append("필수 후보는 `impacts` 에 넣거나 `excluded` 에 사유를 적어야 통과합니다. 근거는 아래 `파일:줄` 을 그대로 써도 됩니다.\n\n");
        int n = 0;
        for (JsonNode c : s.candidates) {
            if (n >= MAX_CANDIDATES) {
                b.append("- … 나머지는 `ripple_impact_candidates` 로 확인\n");
                break;
            }
            boolean must = c.path("enforced").asBoolean();
            if (!must && n >= enforced + 8) {
                continue;
            }
            b.append("- ").append(must ? "**[필수]** " : "").append('`').append(c.path("key").asText()).append("` — 근거 `")
                    .append(c.path("evidence").asText()).append("` · ").append(c.path("reasons").path(0).asText()).append('\n');
            n++;
        }
        if (com.ripple.infra.InfraQueries.isInfra(s.intent)) {
            b.append("\n인프라 후보(servers·components·network)의 근거는 **sample-infra 기준** 경로입니다 (`inventory.yaml:줄`, `config/...:줄`).\n");
        }
        lessons(s, b, "같은 실수를 막으세요");
    }

    private void scope(Session s, StringBuilder b) {
        List<ArtifactIndex.Requirement> reqs = relatedRequirements(s);
        if (!reqs.isEmpty()) {
            b.append("\n### 관련 요구사항 기준선 (원문 — 인용은 여기서 **그대로** 복사)\n");
            for (ArtifactIndex.Requirement r : reqs) {
                b.append("- **").append(r.id()).append("** [").append(r.category()).append("] ").append(r.text()).append('\n');
            }
            b.append("목록에 없으면 `ripple_get_requirements` 로 더 찾으세요. 관련 요구사항이 없으면 NEW 입니다.\n");
        }
        boolean infra = com.ripple.infra.InfraQueries.isInfra(s.intent);
        List<KnowledgeIndex.Hit> clauses = engine.knowledge().search(infra
                ? "보안 취약점 패치 설정 강화 메이저 버전 업그레이드 서버 증설 인증서 구매 비용 점검 시간"
                : "기준선 변경 신규 하자 무상 별도 협의", "contract", infra ? 5 : 3);
        if (!clauses.isEmpty()) {
            b.append("\n### 계약 조항 (판정 기준 — 인용하면 `knowledgeRefs` 에 evidence·quote 그대로)\n");
            for (KnowledgeIndex.Hit h : clauses) {
                b.append("- ").append(h.doc().id).append(" `").append(h.evidence()).append("` \"").append(h.quote()).append("\"\n");
            }
        }
    }

    private void improve(Session s, StringBuilder b) {
        if (s.risk != null) {
            b.append("\n### 하네스 계산 결과\n");
            b.append("- 위험도 ").append(s.risk.path("level").asText()).append(" (").append(s.risk.path("score").asInt()).append("점) — 점수 높은 요인: ");
            List<String> top = new ArrayList<>();
            for (JsonNode f : s.risk.path("factors")) {
                if (f.path("score").asInt() >= 2) {
                    top.add(f.path("name").asText() + " " + f.path("score").asInt());
                }
            }
            b.append(top.isEmpty() ? "없음" : String.join(", ", top)).append('\n');
        }
        if (s.effort != null) {
            b.append("- 참고 소요 ").append(s.effort.path("min").asDouble()).append("~").append(s.effort.path("max").asDouble())
                    .append(" MD · ").append(s.effort.path("precedents").path("note").asText()).append('\n');
        }
        if (s.context != null && s.context.path("incidents").size() > 0) {
            b.append("\n### 같은 곳에서 난 과거 장애 (재발 방지 — 인용하면 `knowledgeRefs` 에 evidence·quote 그대로)\n");
            for (JsonNode i : s.context.path("incidents")) {
                b.append("- ").append(i.path("docId").asText()).append(' ').append(i.path("title").asText()).append(" (")
                        .append(i.path("severity").asInt()).append("등급)");
                if (i.has("lesson")) {
                    b.append(" — `").append(i.path("evidence").asText()).append("` \"").append(i.path("lesson").asText()).append('"');
                }
                b.append('\n');
            }
        }
        if (s.context != null && s.context.path("interfaces").size() > 0) {
            b.append("\n### 영향 받는 외부 연계\n");
            s.context.path("interfaces").forEach(f -> b.append("- ").append(f.path("id").asText()).append(' ').append(f.path("name").asText())
                    .append(" (").append(f.path("partner").asText()).append(")\n"));
        }
        lessons(s, b, "개선 제안에 반영하고, 인용하면 `knowledgeRefs` 에 evidence·quote 그대로");
    }

    private void lessons(Session s, StringBuilder b, String how) {
        List<String> lines = new ArrayList<>();
        JsonNode items = s.effort == null ? null : s.effort.path("precedents").path("items");
        if (items != null && items.size() > 0) {
            for (JsonNode p : items) {
                if (p.has("lesson")) {
                    lines.add("- " + p.path("docId").asText() + " " + p.path("title").asText() + " — `" + p.path("lessonEvidence").asText()
                            + "` \"" + p.path("lesson").asText() + "\"");
                }
            }
        } else if (s.intent != null) {
            for (KnowledgeIndex.Hit h : engine.knowledge().precedents(PrecedentFinder.query(s.cr, s.intent),
                    Json.strings(s.intent, "changeTypes"))) {
                int retro = -1;
                for (int i = h.doc().bodyStartLine - 1; i < h.doc().lines.size(); i++) {
                    if (h.doc().lines.get(i).startsWith("#") && h.doc().lines.get(i).contains("회고") && i + 1 < h.doc().lines.size()) {
                        retro = i + 2;
                    }
                }
                if (retro > 0 && retro <= h.doc().lines.size()) {
                    lines.add("- " + h.doc().id + " " + h.doc().title + " — `" + h.doc().path + ":" + retro + "` \""
                            + h.doc().lines.get(retro - 1).strip() + "\"");
                }
            }
        }
        if (!lines.isEmpty()) {
            b.append("\n### 비슷한 과거 CR 회고 (").append(how).append(")\n");
            lines.forEach(l -> b.append(l).append('\n'));
        }
    }

    private void rejections(String phase, Session s, StringBuilder b) {
        List<String> mine = new ArrayList<>();
        for (String r : s.rejectionLog) {
            if (r.startsWith(phase + ": ")) {
                mine.add(r.substring(phase.length() + 2));
            }
        }
        if (mine.isEmpty()) {
            return;
        }
        b.append("\n### 직전 제출이 거부된 이유 (고쳐서 다시 제출)\n");
        for (String r : mine.subList(Math.max(0, mine.size() - 5), mine.size())) {
            b.append("- ").append(r).append('\n');
        }
    }

    // ------------------------------------------------------------------ 보조

    private static String crText(Session s) {
        return Json.text(s.cr, "title") + " " + Json.text(s.cr, "content");
    }

    /**
     * 관련 기준선 요구사항 — 결정론 점수 = 낱말 겹침 / √(요구사항 길이) + RTM 으로 영향 화면에 연결되면 가산.
     * 긴 요구사항이 겹침 수만으로 앞서지 않게 길이로 나누고, 영향 화면과 이어진 요구사항을 올린다.
     */
    List<ArtifactIndex.Requirement> relatedRequirements(Session s) {
        Set<String> q = new HashSet<>(Tokenizer.tokens(crText(s) + " " + String.join(" ", Json.strings(s.intent, "keywords"))));
        Set<String> screens = new HashSet<>();
        Set<String> programs = new HashSet<>();
        if (s.trace != null) {
            for (JsonNode im : s.trace.path("impacts")) {
                String target = Json.text(im, "target");
                if ("SCREEN".equals(Json.text(im, "kind"))) {
                    screens.add(target);
                }
                if ("SOURCE".equals(Json.text(im, "kind")) && target != null) {
                    engine.index().programs.values().stream()
                            .filter(pg -> pg.path() != null && !pg.path().isBlank() && (target.endsWith(pg.path()) || pg.path().endsWith(target)))
                            .forEach(pg -> programs.add(pg.id()));
                }
            }
        }
        List<Object[]> scored = new ArrayList<>();
        for (ArtifactIndex.Requirement r : engine.index().requirements.values()) {
            List<String> toks = Tokenizer.tokens(r.category() + " " + r.name() + " " + r.text());
            Set<String> t = new HashSet<>(toks);
            t.retainAll(q);
            double score = t.size() / Math.sqrt(Math.max(1, new HashSet<>(toks).size()));
            ArtifactIndex.RtmRow row = engine.index().rtm.get(r.id());
            if (row != null && (row.screens().stream().anyMatch(screens::contains) || row.programs().stream().anyMatch(programs::contains))) {
                score += 0.5;   // RTM 으로 이번 영향 화면·프로그램과 이어진 요구사항
            }
            if (t.size() >= 2) {
                scored.add(new Object[] {r, score});
            }
        }
        scored.sort((x, y) -> (double) y[1] != (double) x[1] ? Double.compare((double) y[1], (double) x[1])
                : ((ArtifactIndex.Requirement) x[0]).id().compareTo(((ArtifactIndex.Requirement) y[0]).id()));
        List<ArtifactIndex.Requirement> out = new ArrayList<>();
        for (int i = 0; i < Math.min(MAX_REQUIREMENTS, scored.size()); i++) {
            out.add((ArtifactIndex.Requirement) scored.get(i)[0]);
        }
        return out;
    }
}
