package com.ripple.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.graph.CodeGraph;
import com.ripple.index.ArtifactIndex;
import com.ripple.knowledge.KnowledgeIndex;
import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 단계별 게이트 — 프롬프트 당부가 아니라 코드 검사로 강제한다.
 * SCHEMA, INFRA_REF, TARGET_EXISTS, EVIDENCE_EXISTS, EVIDENCE_VALID, CANDIDATE_COVERAGE, REQUIREMENT_EXISTS, QUOTE_MATCH, SCOPE_BOUNDARY, KNOWLEDGE_QUOTE.
 * 인프라 영향(SERVER·COMPONENT·NETWORK)은 운영 환경 구성 목록으로 실존을, sample-infra 기준 '파일:줄'로 근거를 검사한다.
 */
public final class Gates {
    public static final Map<String, String> KIND_PREFIX = Map.of(
            "SOURCE", "sources", "SQL", "sql", "SCREEN", "screens", "TABLE", "tables", "CODE", "codes",
            "SERVER", "servers", "COMPONENT", "components", "NETWORK", "network");
    public static final java.util.Set<String> INFRA_KINDS = java.util.Set.of("SERVER", "COMPONENT", "NETWORK");

    private final Spec spec;
    private final ArtifactIndex index;
    private final CodeGraph graph;
    private final SchemaValidator schema;
    private final Map<String, Integer> lineCounts = new LinkedHashMap<>();
    private final java.util.function.Supplier<KnowledgeIndex> knowledge;
    private final com.ripple.infra.InfraIndex infra;

    public Gates(Spec spec, ArtifactIndex index, CodeGraph graph, java.util.function.Supplier<KnowledgeIndex> knowledge,
                 com.ripple.infra.InfraIndex infra) {
        this.spec = spec;
        this.index = index;
        this.graph = graph;
        this.schema = new SchemaValidator(spec);
        this.knowledge = knowledge;
        this.infra = infra;
    }

    public static String key(JsonNode impact) {
        return KIND_PREFIX.getOrDefault(Json.text(impact, "kind"), "?") + ":" + Json.text(impact, "target");
    }

    public List<String> check(String phase, JsonNode payload, Session s) {
        List<String> errors = new ArrayList<>();
        List<String> gates = spec.gates(phase);
        if (gates.contains("SCHEMA")) {
            errors.addAll(schema.validate(phase, payload));
            if (!errors.isEmpty()) {
                return errors;
            }
        }
        if (gates.contains("INFRA_REF")) {
            for (String id : Json.strings(payload, "infraComponents")) {
                if (!infra.components.containsKey(id)) {
                    errors.add("[INFRA_REF] 운영 환경 구성 목록에 없는 구성요소: " + id + " — 있는 구성요소: " + infra.components.keySet()
                            + " (ripple_get_infra 로 확인)");
                }
            }
        }
        if ("TRACE".equals(phase)) {
            checkTrace(payload, s, gates, errors);
        }
        if ("SCOPE".equals(phase)) {
            checkScope(payload, gates, errors);
            if (gates.contains("SCOPE_BOUNDARY")) {
                checkBoundary(payload, s, errors);
            }
        }
        if (gates.contains("KNOWLEDGE_QUOTE") && payload.path("knowledgeRefs").size() > 0) {
            int i = 0;
            for (JsonNode r : payload.path("knowledgeRefs")) {
                String err = knowledge.get().quoteError(Json.text(r, "docId"), Json.text(r, "evidence"), Json.text(r, "quote"), spec.masker::mask);
                if (err != null) {
                    errors.add("[KNOWLEDGE_QUOTE] knowledgeRefs[" + i + "] " + err);
                }
                i++;
            }
        }
        return errors;
    }

    // ------------------------------------------------------------------ TRACE

    private void checkTrace(JsonNode p, Session s, List<String> gates, List<String> errors) {
        Set<String> keys = new HashSet<>();
        int i = 0;
        for (JsonNode im : p.path("impacts")) {
            String kind = Json.text(im, "kind");
            String target = Json.text(im, "target");
            boolean isNew = im.path("newItem").asBoolean(false);
            String ev = Json.text(im, "evidence");
            String where = "impacts[" + i++ + "] " + kind + " " + target;
            keys.add(key(im));
            if (gates.contains("TARGET_EXISTS") && !isNew && !exists(kind, target)) {
                errors.add("[TARGET_EXISTS] " + where + " — 존재하지 않는 대상입니다. 새로 만드는 것이면 newItem: true 로 표시하세요");
            }
            if (gates.contains("TARGET_EXISTS") && isNew && exists(kind, target)) {
                errors.add("[TARGET_EXISTS] " + where + " — 이미 존재하는 대상인데 newItem: true 입니다");
            }
            if (gates.contains("EVIDENCE_EXISTS") && !isNew && (ev == null || ev.isBlank())) {
                errors.add("[EVIDENCE_EXISTS] " + where + " — 근거(파일:줄)가 없습니다");
            }
            if (gates.contains("EVIDENCE_VALID") && ev != null && !ev.isBlank()) {
                String err = INFRA_KINDS.contains(kind) ? infra.evidenceError(ev) : evidenceError(ev);
                if (err != null) {
                    errors.add("[EVIDENCE_VALID] " + where + " — " + err);
                } else if ("SOURCE".equals(kind) && !isNew && !ev.substring(0, ev.lastIndexOf(':')).equals(target)) {
                    errors.add("[EVIDENCE_VALID] " + where + " — 소스 항목의 근거는 같은 파일의 줄이어야 합니다 (근거: " + ev + ")");
                }
            }
        }
        if (gates.contains("CANDIDATE_COVERAGE") && s.candidates != null) {
            Map<String, String> excluded = new LinkedHashMap<>();
            for (JsonNode ex : p.path("excluded")) {
                String t = Json.text(ex, "target");
                String reason = Json.text(ex, "reason");
                if (t != null) {
                    excluded.put(t, reason == null ? "" : reason);
                }
            }
            for (JsonNode c : s.candidates) {
                if (!c.path("enforced").asBoolean()) {
                    continue;
                }
                String k = c.path("key").asText();
                String bare = k.substring(k.indexOf(':') + 1);
                if (keys.contains(k)) {
                    continue;
                }
                String reason = excluded.containsKey(k) ? excluded.get(k) : excluded.get(bare);
                if (reason != null && reason.trim().length() >= 2) {
                    continue;
                }
                errors.add("[CANDIDATE_COVERAGE] 누락 의심: " + k + " — 근거 " + c.path("evidence").asText() + " ("
                        + c.path("reasons").path(0).asText() + "). impacts 에 넣거나 excluded 에 제외 사유를 적으세요");
            }
            checkBundleSync(keys, errors);
        }
    }

    /**
     * 메시지 파일 동기화 — 언어별 메시지 파일 중 하나라도 고친다고 했는데, 프로젝트에 키 동기화 시험이 있으면
     * 그 시험이 검사하는 나머지 언어 파일도 모두 고쳐야 한다. 이때는 제외 사유를 적어도 통과시키지 않는다.
     * (블라인드 검증 CR-108 에서 AI 가 "기본 문구로 대체 표시"라는 틀린 사유로 8개를 빼고 통과한 구멍을 막음)
     */
    private void checkBundleSync(Set<String> keys, List<String> errors) {
        BundleSync b = bundleSync();
        if (b == null) {
            return;
        }
        boolean touched = b.bundles.stream().anyMatch(x -> keys.contains("sources:" + x));
        if (!touched) {
            return;   // 문구를 바꾸지 않는 요청이면 메시지 파일을 빼는 것이 맞다
        }
        List<String> missing = new ArrayList<>();
        for (String x : b.bundles) {
            if (!b.skipped.contains(x) && !keys.contains("sources:" + x)) {
                missing.add(x);
            }
        }
        if (!missing.isEmpty()) {
            errors.add("[CANDIDATE_COVERAGE] 메시지 파일 동기화: 메시지 파일을 고친다고 했는데 " + missing.size() + "개가 빠졌습니다 " + missing
                    + " — 키 동기화 시험(" + b.test + ")이 모든 언어 파일의 키가 같은지 검사하므로 사유를 적어도 뺄 수 없습니다. 모두 impacts 에 넣으세요"
                    + (b.skipped.isEmpty() ? "" : " (이 시험이 건너뛰는 파일: " + b.skipped + ")"));
        }
    }

    private record BundleSync(List<String> bundles, Set<String> skipped, String test) {
    }

    private BundleSync bundleSyncCache;
    private boolean bundleSyncDone;

    /** 언어별 메시지 파일 목록과 키 동기화 시험(있으면). 시험 코드에 파일 이름이 그대로 적힌 언어 파일은 시험이 건너뛰는 것으로 본다. */
    private synchronized BundleSync bundleSync() {
        if (bundleSyncDone) {
            return bundleSyncCache;
        }
        bundleSyncDone = true;
        java.nio.file.Path root = spec.sourceRoot();
        java.nio.file.Path res = root.resolve("src/main/resources");
        java.nio.file.Path test = root.resolve("src/test");
        if (!Files.isDirectory(res) || !Files.isDirectory(test)) {
            return null;
        }
        List<String> bundles = new ArrayList<>();
        try (var st = Files.walk(res)) {
            st.filter(Files::isRegularFile).sorted().forEach(f -> {
                if (f.getFileName().toString().matches("messages(_[A-Za-z]{2}([_-][A-Za-z]{2})?)?\\.properties")) {
                    bundles.add(root.relativize(f).toString().replace('\\', '/'));
                }
            });
        } catch (java.io.IOException e) {
            return null;
        }
        if (bundles.size() < 2) {
            return null;
        }
        try (var st = Files.walk(test)) {
            for (java.nio.file.Path f : st.filter(Files::isRegularFile).filter(x -> x.toString().endsWith(".java") || x.toString().endsWith(".kt")).sorted().toList()) {
                String body = String.join("\n", com.ripple.util.Files2.lines(f));
                boolean sync = body.contains("messages") && body.contains(".properties") && body.contains("Properties")
                        && (body.contains("Keys") || body.contains("keys"));
                if (!sync) {
                    continue;
                }
                Set<String> skipped = new HashSet<>();
                for (String x : bundles) {
                    String name = x.substring(x.lastIndexOf('/') + 1);
                    if (!name.equals("messages.properties") && body.contains("\"" + name + "\"")) {
                        skipped.add(x);
                    }
                }
                bundleSyncCache = new BundleSync(bundles, skipped, root.relativize(f).toString().replace('\\', '/'));
                return bundleSyncCache;
            }
        } catch (java.io.IOException e) {
            return null;
        }
        return null;
    }

    public boolean exists(String kind, String target) {
        if (target == null) {
            return false;
        }
        return switch (kind) {
            case "SOURCE" -> Files.isRegularFile(spec.sourceRoot().resolve(target)) && !target.contains("..");
            case "SQL" -> graph.sql.containsKey(target);
            case "SCREEN" -> index.screens.containsKey(target);
            case "TABLE" -> graph.tables.containsKey(target);
            case "CODE" -> graph.codeGroups.containsKey(target);
            case "SERVER", "COMPONENT", "NETWORK" -> infra.exists(kind, target);
            default -> false;
        };
    }

    /** "경로:줄" 이 실제로 있는지. 문제가 없으면 null. */
    public String evidenceError(String ev) {
        int c = ev.lastIndexOf(':');
        if (c <= 0) {
            return "근거 형식은 '경로:줄번호' 입니다: " + ev;
        }
        String path = ev.substring(0, c);
        int line;
        try {
            line = Integer.parseInt(ev.substring(c + 1).trim());
        } catch (NumberFormatException e) {
            return "줄 번호가 숫자가 아닙니다: " + ev;
        }
        if (path.contains("..")) {
            return "상위 경로(..)는 쓸 수 없습니다: " + ev;
        }
        Path f = spec.sourceRoot().resolve(path);
        if (!Files.isRegularFile(f)) {
            return "근거 파일이 없습니다: " + path;
        }
        int n = lineCounts.computeIfAbsent(path, k -> Files2.lines(f).size());
        if (line < 1 || line > n) {
            return "줄 번호 범위 오류: " + path + " 는 " + n + "줄인데 " + line + "줄을 근거로 들었습니다";
        }
        return null;
    }

    // ------------------------------------------------------------------ SCOPE

    private void checkScope(JsonNode p, List<String> gates, List<String> errors) {
        String decision = Json.text(p, "decision");
        List<String> ids = Json.strings(p, "requirementIds");
        if (gates.contains("REQUIREMENT_EXISTS")) {
            for (String id : ids) {
                if (!index.requirements.containsKey(id)) {
                    errors.add("[REQUIREMENT_EXISTS] 요구사항 기준선에 없는 ID: " + id);
                }
            }
        }
        int quotes = 0;
        for (JsonNode q : p.path("quotes")) {
            quotes++;
            String rid = Json.text(q, "requirementId");
            String text = Json.text(q, "text");
            ArtifactIndex.Requirement r = index.requirements.get(rid);
            if (r == null) {
                errors.add("[REQUIREMENT_EXISTS] 인용한 요구사항이 없습니다: " + rid);
                continue;
            }
            if (gates.contains("QUOTE_MATCH") && (text == null || !quoted(r.text(), text) || norm(text).length() < 5)) {
                errors.add("[QUOTE_MATCH] " + rid + " 인용이 원문과 다릅니다. 원문 그대로 옮겨 주세요 — 원문: \"" + r.text() + "\"");
            }
        }
        if (("IN_SCOPE".equals(decision) || "CHANGE".equals(decision)) && quotes == 0) {
            errors.add("[QUOTE_MATCH] " + decision + " 판정은 근거 요구사항 원문 인용이 1건 이상 필요합니다");
        }
    }

    /**
     * 신규/변경 경계 — AI 가 세 질문에 답한 내용(boundary)과 판정이 맞는지, 앞 단계(의도 해석)와 어긋나지 않는지 본다.
     * ① 기준선이 이미 요구하는 일(결함 수정·정해진 운영 작업)인가 → IN_SCOPE
     * ② 기존 기능이 하지 않던 새 동작·새 업무 흐름·새 외부 연계가 필요한가 → NEW
     * ③ 기준선 문장 하나의 값·항목만 바꿔 쓰면 요청을 다 설명할 수 있는가 → CHANGE
     * 규칙과 다르게 판정하려면 override 에 사유를 적는다 (정합성 점검 C17 로 담당자 확인 대상이 된다).
     */
    private void checkBoundary(JsonNode p, Session s, List<String> errors) {
        String decision = Json.text(p, "decision");
        JsonNode b = p.path("boundary");
        if (b.isMissingNode() || b.isNull()) {
            return;   // 형식 검사(SCHEMA)가 먼저 잡는다
        }
        boolean within = b.path("withinBaseline").asBoolean(false);
        String newCap = Json.text(b, "newCapability");
        boolean hasNew = newCap != null && !newCap.isBlank();
        JsonNode rw = b.path("rewrite");
        boolean hasRewrite = rw.isObject();
        String override = Json.text(b, "override");
        boolean overridden = override != null && override.strip().length() >= 10;

        if (hasRewrite) {   // ③ 고쳐 쓴 문장은 실제 기준선 문장에서 출발해야 한다
            String rid = Json.text(rw, "requirementId");
            String before = Json.text(rw, "before");
            String after = Json.text(rw, "after");
            ArtifactIndex.Requirement r = index.requirements.get(rid);
            if (r == null) {
                errors.add("[SCOPE_BOUNDARY] boundary.rewrite 의 요구사항이 기준선에 없습니다: " + rid);
            } else if (before == null || norm(before).length() < 5 || !quoted(r.text(), before)) {
                errors.add("[SCOPE_BOUNDARY] boundary.rewrite.before 는 " + rid + " 원문 그대로여야 합니다 — 원문: \"" + r.text() + "\"");
            }
            if (after == null || norm(after).equals(norm(before))) {
                errors.add("[SCOPE_BOUNDARY] boundary.rewrite.after 에 값·항목을 바꾼 문장을 적어 주세요");
            }
        }

        // 앞 단계(의도 해석)와의 일관성 — AI 가 스스로 '신규 기능'·'새 외부 연계'라고 한 것을 판정에서 뒤집지 않게
        List<String> types = s == null || s.intent == null ? List.of() : Json.strings(s.intent, "changeTypes");
        List<String> newPartners = s == null || s.intent == null ? List.of() : newExternalSystems(Json.strings(s.intent, "externalSystems"));
        boolean intentNew = types.contains("NEW_FEATURE") || types.contains("EXTERNAL_INTEGRATION") && !newPartners.isEmpty();
        if (intentNew && !hasNew && !overridden) {
            errors.add("[SCOPE_BOUNDARY] 의도 해석에서 " + (types.contains("NEW_FEATURE") ? "'신규 기능(NEW_FEATURE)'" : "기존 연계에 없는 외부 연계 " + newPartners)
                    + " 이라고 했는데 boundary.newCapability 가 비어 있습니다. 새로 필요한 동작·연계를 한 문장으로 적고 NEW 로 판정하세요"
                    + " (기존 연계 대상: " + partners() + "). 그래도 다르게 판정해야 하면 boundary.override 에 사유를 적으세요");
        }

        String expected = within ? "IN_SCOPE" : hasNew ? "NEW" : hasRewrite ? "CHANGE" : null;
        if (expected == null) {
            errors.add("[SCOPE_BOUNDARY] 세 질문 중 하나에는 답해야 합니다 — withinBaseline: true(기준선이 이미 요구하는 일), "
                    + "newCapability(새 동작·흐름·연계), rewrite(기준선 문장의 값·항목만 바꾼 문장)");
            return;
        }
        if (!expected.equals(decision) && !overridden) {
            String why = switch (expected) {
                case "IN_SCOPE" -> "기준선이 이미 요구하는 일(withinBaseline: true)이면 IN_SCOPE 입니다";
                case "NEW" -> "기존 기능이 하지 않던 새 동작·연계(\"" + newCap + "\")가 필요하면, 관련 요구사항이 있어도 NEW 입니다";
                default -> "기준선 문장의 값·항목만 바꾸면 되는 요청(rewrite)이면 CHANGE 입니다";
            };
            errors.add("[SCOPE_BOUNDARY] 판정 " + decision + " 이 경계 규칙과 다릅니다 — " + why
                    + ". 규칙과 다르게 판정해야 한다면 boundary.override 에 사유를 적으세요 (담당자 확인 대상이 됩니다)");
        }
    }

    /** 인터페이스 정의서의 상대 시스템에 없는 외부 연계 대상 (새 연계). */
    List<String> newExternalSystems(List<String> names) {
        List<String> known = new ArrayList<>();
        for (ArtifactIndex.Interface f : index.interfaces.values()) {
            known.add(key(f.partner()));
            known.add(key(f.partner().replaceAll("\\(.*?\\)", "")));
            known.add(key(f.name()));
        }
        List<String> out = new ArrayList<>();
        for (String n : names) {
            String k = key(n);
            if (k.isEmpty()) {
                continue;
            }
            boolean match = known.stream().anyMatch(x -> !x.isEmpty() && (k.contains(x) || x.contains(k)));
            if (!match) {
                out.add(n);
            }
        }
        return out;
    }

    private String partners() {
        java.util.LinkedHashSet<String> p = new java.util.LinkedHashSet<>();
        index.interfaces.values().forEach(f -> p.add(f.partner()));
        return p.toString();
    }

    private static String key(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s()·,./-]", "");
    }

    /** 원문 그대로이거나, AI 가 받은 가린 원문 그대로이면 인용으로 인정 */
    private boolean quoted(String original, String quote) {
        return norm(original).contains(norm(quote)) || norm(spec.masker.mask(original)).contains(norm(quote));
    }

    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }
}
