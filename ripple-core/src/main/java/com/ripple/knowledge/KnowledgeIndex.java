package com.ripple.knowledge;

import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 지식 문서 검색 색인 — BM25 (외부 라이브러리·API 키 없음, 결정론).
 * approved 문서만 색인하고, 결과마다 출처(id, 경로:줄)와 근거 문장을 돌려준다.
 * 요구사항 기준선은 대상이 아니다 (ArtifactIndex 에서 ID 로 정확히 조회).
 */
public final class KnowledgeIndex {

    /** 검색 결과 한 건. evidence = "knowledge/…/X.md:줄", quote = 그 줄의 원문. */
    public record Hit(KnowledgeDoc doc, double score, List<String> matched, String evidence, String quote) {
        /** 원본 파일 위치 ("계약서.pdf 3쪽") — 파일에서 수집한 문서만, 아니면 null. */
        public String source() {
            int c = evidence.lastIndexOf(':');
            try {
                return doc.sourceAt(Integer.parseInt(evidence.substring(c + 1)));
            } catch (RuntimeException e) {
                return doc.source();
            }
        }
    }

    private final Map<String, Object> schema;
    private final List<KnowledgeDoc> all = new ArrayList<>();
    private final List<KnowledgeDoc> indexed = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();
    /**
     * 색인 단위. 손으로 쓴 지식 문서는 문서 하나가 한 단위. 파일에서 수집한 문서는 절(## 제목)마다 한 단위로 나눠,
     * 긴 문서가 길이 보정 때문에 밀리지 않고 근거 줄도 맞는 절 안에서 고르게 한다. from·to = 파일 줄 인덱스(0부터, to 미포함).
     */
    record Unit(int doc, int from, int to, String section) {
    }

    static final int SECTION_MAX_LINES = 30;   // 절이 이보다 길면 이 줄 수마다 더 나눈다
    static final int SPLIT_MIN_LINES = 25;     // 본문이 이보다 짧은 문서는 나누지 않는다

    private final List<Unit> units = new ArrayList<>();
    private final List<Map<String, Double>> tf = new ArrayList<>();
    private final List<Double> len = new ArrayList<>();
    private final Map<String, Integer> df = new HashMap<>();
    private double avgLen;
    private final double k1;
    private final double b;
    private final double titleBoost;
    private final double metaBoost;
    public final long buildMillis;

    public KnowledgeIndex(Spec spec) {
        this.schema = spec.knowledgeSchema;
        Map<String, Object> search = Yaml.map(schema, "search");
        this.k1 = Yaml.num(search, "k1", 1.2);
        this.b = Yaml.num(search, "b", 0.75);
        this.titleBoost = Yaml.num(search, "titleBoost", 2.0);
        this.metaBoost = Yaml.num(search, "metaBoost", 1.5);
        long t0 = System.currentTimeMillis();
        Path root = spec.knowledgeRoot();
        if (root != null && Files.isDirectory(root)) {
            load(spec.root, root);
        }
        build();
        this.buildMillis = System.currentTimeMillis() - t0;
    }

    // ------------------------------------------------------------------ 적재·검증

    private void load(Path repoRoot, Path root) {
        List<Path> files;
        try (Stream<Path> s = Files.walk(root)) {
            files = s.filter(p -> p.toString().endsWith(".md") && !p.getFileName().toString().equalsIgnoreCase("README.md"))
                    .sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String indexStatus = Yaml.str(schema, "indexStatus") == null ? "approved" : Yaml.str(schema, "indexStatus");
        Set<String> ids = new HashSet<>();
        for (Path p : files) {
            String rel = Files2.slash(repoRoot.relativize(p));
            List<String> lines = Files2.lines(p);
            if (lines.isEmpty() || !lines.get(0).trim().equals("---")) {
                errors.add(rel + ": YAML 머리말(---)이 없습니다");
                continue;
            }
            int end = -1;
            for (int i = 1; i < lines.size(); i++) {
                if (lines.get(i).trim().equals("---")) {
                    end = i;
                    break;
                }
            }
            if (end < 0) {
                errors.add(rel + ": 머리말이 닫히지 않았습니다");
                continue;
            }
            Map<String, Object> meta;
            try {
                Object o = new org.yaml.snakeyaml.Yaml().load(String.join("\n", lines.subList(1, end)));
                @SuppressWarnings("unchecked")
                Map<String, Object> m = o instanceof Map ? (Map<String, Object>) o : Map.of();
                meta = m;
            } catch (RuntimeException e) {
                errors.add(rel + ": 머리말 YAML 오류 — " + e.getMessage());
                continue;
            }
            KnowledgeDoc d = new KnowledgeDoc(rel, meta, lines, end + 2);
            validate(d);
            if (d.id != null && !ids.add(d.id)) {
                errors.add(rel + ": 중복 id " + d.id);
            }
            all.add(d);
            if (indexStatus.equals(d.status)) {
                indexed.add(d);
            }
        }
    }

    private void validate(KnowledgeDoc d) {
        Map<String, Object> types = Yaml.map(schema, "types");
        if (d.type == null || !types.containsKey(d.type)) {
            errors.add(d.path + ": 알 수 없는 type '" + d.type + "' — 허용: " + types.keySet());
            return;
        }
        for (String f : Yaml.strings(types.get(d.type), "required")) {
            Object v = d.meta.get(f);
            if (v == null || (v instanceof String str && str.isBlank())) {
                errors.add(d.path + ": 필수 메타데이터 누락 " + f);
            }
        }
        if ("approved".equals(d.status)) {
            for (String f : Yaml.strings(types.get(d.type), "numeric")) {
                Object v = d.meta.get(f);
                if (v != null && !(v instanceof Number)) {
                    errors.add(d.path + ": " + f + " 는 숫자여야 합니다 (값: " + v + ")");
                }
            }
        }
    }

    // ------------------------------------------------------------------ BM25

    private void build() {
        double total = 0;
        for (int di = 0; di < indexed.size(); di++) {
            KnowledgeDoc d = indexed.get(di);
            List<String> metaText = new ArrayList<>();
            for (String k : List.of("aliases", "codeTokens", "changeTypes", "requirementIds", "screens")) {
                metaText.addAll(d.strings(k));
            }
            for (Unit u : sections(di, d)) {
                Map<String, Double> f = new HashMap<>();
                add(f, Tokenizer.tokens(d.title), titleBoost);
                add(f, Tokenizer.tokens(String.join(" ", metaText)), metaBoost);
                if (u.section() != null) {
                    add(f, Tokenizer.tokens(u.section()), titleBoost);
                }
                StringBuilder body = new StringBuilder();
                for (int i = u.from(); i < u.to(); i++) {
                    if (!KnowledgeDoc.isMeta(d.lines.get(i))) {
                        body.append(d.lines.get(i)).append('\n');
                    }
                }
                add(f, Tokenizer.tokens(body.toString()), 1.0);
                double l = f.values().stream().mapToDouble(Double::doubleValue).sum();
                units.add(u);
                tf.add(f);
                len.add(l);
                total += l;
                for (String t : f.keySet()) {
                    df.merge(t, 1, Integer::sum);
                }
            }
        }
        avgLen = units.isEmpty() ? 1 : total / units.size();
    }

    /** 문서를 색인 단위로 나눈다 — 수집 문서만 ## 제목마다, 긴 절은 SECTION_MAX_LINES 줄마다. */
    static List<Unit> sections(int di, KnowledgeDoc d) {
        int start = Math.min(d.bodyStartLine - 1, d.lines.size());
        int end = d.lines.size();
        long bodyLines = d.lines.subList(start, end).stream().filter(x -> !x.isBlank() && !KnowledgeDoc.isMeta(x)).count();
        if (d.source() == null || bodyLines < SPLIT_MIN_LINES) {
            return List.of(new Unit(di, start, end, null));
        }
        List<Unit> out = new ArrayList<>();
        int from = start;
        String name = null;
        int count = 0;
        for (int i = start; i < end; i++) {
            String line = d.lines.get(i);
            boolean head = line.startsWith("## ");
            if ((head && count > 0) || count >= SECTION_MAX_LINES) {
                out.add(new Unit(di, from, i, name));
                from = i;
                count = 0;
                // 긴 절을 잘라 낸 다음 조각도 같은 절 제목(name)을 그대로 쓴다
            }
            if (head) {
                name = line.substring(3).strip();
            }
            if (!line.isBlank() && !KnowledgeDoc.isMeta(line)) {
                count++;
            }
        }
        if (from < end) {
            out.add(new Unit(di, from, end, name));
        }
        return out;
    }

    /** 색인 단위 수 (수집 문서는 절마다). */
    public int unitCount() {
        return units.size();
    }

    private static void add(Map<String, Double> f, List<String> toks, double w) {
        for (String t : toks) {
            f.merge(t, w, Double::sum);
        }
    }

    /** type 이 null 이면 전체. 점수 내림차순, 같으면 id 오름차순 (결정론). */
    public List<Hit> search(String query, String type, int k) {
        Set<String> q = new LinkedHashSet<>(Tokenizer.tokens(query));
        int n = units.size();
        Map<Integer, double[]> best = new HashMap<>();          // 문서 → [점수, 단위 인덱스] — 문서마다 가장 맞는 절 하나
        Map<Integer, List<String>> bestMatched = new HashMap<>();
        for (int i = 0; i < n; i++) {
            Unit u = units.get(i);
            KnowledgeDoc d = indexed.get(u.doc());
            if (type != null && !type.equals(d.type)) {
                continue;
            }
            Map<String, Double> f = tf.get(i);
            double score = 0;
            List<String> matched = new ArrayList<>();
            for (String t : q) {
                Double c = f.get(t);
                if (c == null) {
                    continue;
                }
                int dfT = df.getOrDefault(t, 0);
                double idf = Math.log(1 + (n - dfT + 0.5) / (dfT + 0.5));
                score += idf * (c * (k1 + 1)) / (c + k1 * (1 - b + b * len.get(i) / avgLen));
                matched.add(t);
            }
            if (score > 0 && (!best.containsKey(u.doc()) || score > best.get(u.doc())[0])) {
                best.put(u.doc(), new double[] {score, i});
                bestMatched.put(u.doc(), matched);
            }
        }
        List<Hit> hits = new ArrayList<>();
        for (Map.Entry<Integer, double[]> e : best.entrySet()) {
            Unit u = units.get((int) e.getValue()[1]);
            hits.add(hit(indexed.get(e.getKey()), round(e.getValue()[0]), bestMatched.get(e.getKey()), q, u));
        }
        hits.sort((x, y) -> x.score() != y.score() ? Double.compare(y.score(), x.score()) : x.doc().id.compareTo(y.doc().id));
        return hits.size() > k ? new ArrayList<>(hits.subList(0, k)) : hits;
    }

    /** 근거 줄 — 본문에서 질의 토큰이 가장 많이 겹치는 줄 (같으면 앞 줄). */
    private Hit hit(KnowledgeDoc d, double score, List<String> matched, Set<String> q, Unit u) {
        int bestLine = Math.max(d.bodyStartLine, u.from() + 1);
        int best = -1;
        boolean ingested = d.source() != null;   // 파일에서 뽑은 문서는 소제목(슬라이드 제목 등)도 근거가 될 수 있음
        for (int i = Math.max(d.bodyStartLine - 1, u.from()); i < u.to(); i++) {
            String line = d.lines.get(i);
            boolean heading = line.startsWith("#");
            if (line.isBlank() || KnowledgeDoc.isMeta(line) || (heading && (!ingested || line.startsWith("# ")))) {
                continue;
            }
            Set<String> lt = new HashSet<>(Tokenizer.tokens(line));
            lt.retainAll(q);
            int lineScore = lt.size() * 2 - (heading ? 1 : 0);
            if (lineScore > best) {
                best = lineScore;
                bestLine = i + 1;
            }
        }
        String quote = bestLine - 1 < d.lines.size()
                ? d.lines.get(bestLine - 1).replaceFirst("^#{2,6}\\s+", "").replaceFirst("^[-*]\\s*", "").replaceFirst("^\\\\", "").trim() : "";
        return new Hit(d, score, matched, d.path + ":" + bestLine, quote);
    }

    /**
     * 유사 과거 CR — 본문 BM25 점수에 변경유형 겹침(Jaccard)을 곱해 보정. 하네스가 계산하는 결정론 규칙.
     * score' = bm25 × (1 + 0.5 × |유형 ∩| / |유형 ∪|)
     */
    public List<Hit> similarCrs(String text, List<String> changeTypes, int k) {
        List<Hit> base = search(text, "past-cr", Integer.MAX_VALUE);
        Set<String> want = new HashSet<>(changeTypes == null ? List.of() : changeTypes);
        List<Hit> out = new ArrayList<>();
        for (Hit h : base) {
            Set<String> have = new HashSet<>(h.doc().strings("changeTypes"));
            Set<String> inter = new HashSet<>(have);
            inter.retainAll(want);
            Set<String> union = new HashSet<>(have);
            union.addAll(want);
            double jac = union.isEmpty() ? 0 : inter.size() * 1.0 / union.size();
            out.add(new Hit(h.doc(), round(h.score() * (1 + 0.5 * jac)), h.matched(), h.evidence(), h.quote()));
        }
        out.sort((x, y) -> x.score() != y.score() ? Double.compare(y.score(), x.score()) : x.doc().id.compareTo(y.doc().id));
        return out.size() > k ? new ArrayList<>(out.subList(0, k)) : out;
    }

    /**
     * 하네스용 유사 과거 CR — knowledge-schema.yaml precedent 설정(k, minScore, relativeToTop)으로 거른다.
     * 1위 점수의 일정 비율 미만·절대 점수 미만은 버린다 (억지로 비슷한 사례를 만들지 않는다).
     */
    public List<Hit> precedents(String text, List<String> changeTypes) {
        Map<String, Object> cfg = Yaml.map(schema, "precedent");
        int k = (int) Yaml.num(cfg, "k", 3);
        double minScore = Yaml.num(cfg, "minScore", 10.0);
        double rel = Yaml.num(cfg, "relativeToTop", 0.6);
        List<Hit> all = similarCrs(text, changeTypes, k);
        if (all.isEmpty() || all.get(0).score() < minScore) {
            return List.of();
        }
        double top = all.get(0).score();
        return all.stream().filter(h -> h.score() >= minScore && h.score() >= top * rel).toList();
    }

    /**
     * 지식 문서 인용 검사 (KNOWLEDGE_QUOTE) — 문제가 없으면 null.
     * docId 가 승인 문서이고, evidence 가 그 문서의 실제 줄이며, quote 가 그 줄 원문의 일부인지.
     */
    public String quoteError(String docId, String evidence, String quote) {
        return quoteError(docId, evidence, quote, s -> s);
    }

    /** view: AI 가 받은 모양(가린 원문) — 원문이나 가린 원문 어느 쪽과 같아도 인정 */
    public String quoteError(String docId, String evidence, String quote, java.util.function.UnaryOperator<String> view) {
        KnowledgeDoc d = docId == null ? null : get(docId);
        if (d == null) {
            return "지식 문서가 없습니다: " + docId;
        }
        if (!indexed.contains(d)) {
            return docId + " 는 승인(approved) 문서가 아닙니다 (상태 " + d.status + ") — 인용할 수 없습니다";
        }
        int c = evidence == null ? -1 : evidence.lastIndexOf(':');
        if (c <= 0 || !evidence.substring(0, c).equals(d.path)) {
            return "근거 경로가 " + docId + " 문서와 다릅니다 — " + d.path + ":줄 형식이어야 합니다 (받은 값 " + evidence + ")";
        }
        int line;
        try {
            line = Integer.parseInt(evidence.substring(c + 1).trim());
        } catch (NumberFormatException e) {
            return "줄 번호가 숫자가 아닙니다: " + evidence;
        }
        if (line < d.bodyStartLine || line > d.lines.size()) {
            return "줄 번호 범위 오류: " + d.path + " 본문은 " + d.bodyStartLine + "~" + d.lines.size() + "줄인데 " + line + "줄을 근거로 들었습니다";
        }
        String original = d.lines.get(line - 1);
        String nq = norm(quote);
        if (nq.length() < 5 || !(norm(original).contains(nq) || norm(view.apply(original)).contains(nq))) {
            return evidence + " 인용이 원문과 다릅니다. 원문 그대로 옮겨 주세요 — 원문: \"" + original.replaceFirst("^[-*]\\s*", "").trim() + "\"";
        }
        return null;
    }

    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    // ------------------------------------------------------------------ 조회

    public KnowledgeDoc get(String id) {
        return all.stream().filter(d -> id.equals(d.id)).findFirst().orElse(null);
    }

    public List<KnowledgeDoc> all() {
        return Collections.unmodifiableList(all);
    }

    public List<KnowledgeDoc> indexed() {
        return Collections.unmodifiableList(indexed);
    }

    public List<String> errors() {
        return Collections.unmodifiableList(errors);
    }

    public Map<String, Integer> countByType() {
        Map<String, Integer> m = new LinkedHashMap<>();
        indexed.forEach(d -> m.merge(d.type, 1, Integer::sum));
        return m;
    }

    public int vocabularySize() {
        return df.size();
    }
}
