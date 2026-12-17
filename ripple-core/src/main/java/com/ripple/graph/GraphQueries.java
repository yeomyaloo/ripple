package com.ripple.graph;

import com.ripple.graph.CodeGraph.CallEdge;
import com.ripple.graph.CodeGraph.Check;
import com.ripple.graph.CodeGraph.CodeGroup;
import com.ripple.graph.CodeGraph.ConstDef;
import com.ripple.graph.CodeGraph.JavaClass;
import com.ripple.graph.CodeGraph.Occurrence;
import com.ripple.graph.CodeGraph.SqlStmt;
import com.ripple.graph.CodeGraph.Table;
import com.ripple.graph.CodeGraph.Template;
import com.ripple.graph.CodeGraph.ValueSet;
import com.ripple.index.ArtifactIndex;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 그래프 조회: 영향 후보(필수 후보 규칙), 참조 찾기, 화면 단면, 호출자→화면 역추적. */
public final class GraphQueries {

    /** 영향 후보. key = "sources:경로" | "sql:Mapper.id" | "screens:화면ID" | "tables:테이블" | "codes:그룹". */
    public static final class Candidate {
        public final String key;
        public boolean enforced;
        public final List<String> reasons = new ArrayList<>();
        public String evidence;
        /** 관련도 — 높을수록 먼저 보여 준다 (필수 > 입력 흐름 > 구체적인 이름 일치 > 흔한 낱말 일치) */
        public int score;

        public Candidate(String key) {
            this.key = key;
        }

        public String kind() {
            return switch (key.substring(0, key.indexOf(':'))) {
                case "sources" -> "SOURCE";
                case "sql" -> "SQL";
                case "screens" -> "SCREEN";
                case "tables" -> "TABLE";
                case "servers" -> "SERVER";
                case "components" -> "COMPONENT";
                case "network" -> "NETWORK";
                default -> "CODE";
            };
        }

        public String target() {
            return key.substring(key.indexOf(':') + 1);
        }
    }

    /** INTENT 에서 필요한 값만 뽑은 입력. */
    public record IntentInput(List<String> changeTypes, List<String> keywords, String valueSet, String policyConstant) {
    }

    private final CodeGraph g;
    private final ArtifactIndex index;
    private final Map<String, Object> terms;

    public GraphQueries(CodeGraph g, ArtifactIndex index, Map<String, Object> terms) {
        this.g = g;
        this.index = index;
        this.terms = terms;
    }

    public CodeGraph graph() {
        return g;
    }

    // ================================================================== 영향 후보

    public List<Candidate> candidates(IntentInput in) {
        Map<String, Candidate> out = new LinkedHashMap<>();
        List<String> types = in.changeTypes() == null ? List.of() : in.changeTypes();

        if (types.contains("CODE_VALUE_ADD")) {
            ValueSet named = g.valueSet(in.valueSet());
            if (named == null && in.keywords() != null) {
                // 값 집합 이름을 못 댔으면(enum 이 없는 코드) 키워드에 든 기존 값(예: GOLD)으로 문자열 값 집합을 찾는다
                Set<ValueSet> hits = new LinkedHashSet<>();
                for (String k : in.keywords()) {
                    ValueSet v = g.literalSetOf(k == null ? null : k.strip());
                    if (v != null) {
                        hits.add(v);
                    }
                }
                named = hits.size() == 1 ? hits.iterator().next() : null;
            }
            final ValueSet vs = named;
            if (vs != null) {
                if (vs.enumFile != null) {
                    add(out, "sources:" + vs.enumFile, true, "값 집합 정의(" + vs.enumClass + ")", vs.enumFile + ":" + vs.enumLine);
                }
                for (Map.Entry<String, List<Occurrence>> site : listingSites(vs).entrySet()) {
                    List<Occurrence> occ = site.getValue();
                    Occurrence first = occ.get(0);
                    Set<String> vals = new LinkedHashSet<>();
                    occ.forEach(o -> vals.add(normalizeValue(vs, o.value())));
                    add(out, first.siteKey(), true, "값 " + vals.size() + "개 나열 " + vals + " (" + site.getKey() + ")",
                            first.file() + ":" + first.line());
                }
            }
        }

        if (types.contains("POLICY_VALUE_CHANGE") && in.policyConstant() != null) {
            ConstDef def = g.constant(in.policyConstant());
            if (def != null) {
                JavaClass owner = g.classes.get(def.className());
                add(out, "sources:" + owner.path, true, "정책 상수 정의 " + def.name() + "=" + def.value(), owner.path + ":" + def.line());
                for (Occurrence o : policyDuplicates(def)) {
                    add(out, o.siteKey(), true, "같은 값 중복 하드코딩 \"" + o.value() + "\"", o.file() + ":" + o.line());
                }
                for (Occurrence o : g.occurrences) {
                    if ("CONST_REF".equals(o.kind()) && o.value().equals(def.name())) {
                        add(out, o.siteKey(), false, "상수 참조 " + def.name(), o.file() + ":" + o.line());
                    }
                }
            }
        }

        // ---------------- 키워드 기반 후보 (필수 아님)
        Set<String> tokens = tokens(in.keywords());
        Set<String> korean = new LinkedHashSet<>();
        if (in.keywords() != null) {
            in.keywords().stream().filter(k -> !k.isBlank() && !isAscii(k)).forEach(korean::add);
        }
        for (JavaClass c : g.classes.values()) {
            String n = c.name.toLowerCase(Locale.ROOT);
            for (String t : tokens) {
                if (n.contains(stem(t))) {
                    add(out, "sources:" + c.path, false, "클래스명 일치(" + t + ")", c.path + ":" + c.line);
                } else if (c.fieldTypes.keySet().stream().anyMatch(f -> !f.startsWith("local:") && squash(f).equals(squash(t)))) {
                    add(out, "sources:" + c.path, false, "필드명 일치(" + t + ")", c.path + ":" + c.line);
                }
            }
        }
        for (SqlStmt s : g.sql.values()) {
            String id = s.id.toLowerCase(Locale.ROOT);
            for (String t : tokens) {
                String st = stem(t);
                boolean hit = id.contains(st)
                        || (squash(t).length() >= 4 && s.columns.stream()
                        .anyMatch(col -> squash(col.substring(col.indexOf('.') + 1)).equals(squash(t))));
                if (hit) {
                    add(out, "sql:" + s.key(), false, "SQL 구문·컬럼 일치(" + t + ")", s.file + ":" + s.line);
                }
            }
        }
        for (Template t : g.templates.values()) {
            if (t.screenId == null) {
                continue;
            }
            ArtifactIndex.Screen sc = index.screens.get(t.screenId);
            for (String k : korean) {
                String kk = k.replace(" ", "");
                String nn = sc.name().replace(" ", "");
                if (nn.contains(kk) || (kk.contains(nn) && nn.length() >= 2)) {
                    add(out, "screens:" + t.screenId, false, "화면명 일치(" + k + ")", t.path + ":1");
                }
            }
            for (String tk : tokens) {
                if (t.rel.toLowerCase(Locale.ROOT).contains(tk) || t.fields.contains(squash(tk))) {
                    add(out, "screens:" + t.screenId, false, "템플릿 일치(" + tk + ")", t.path + ":1");
                }
            }
        }
        for (Table t : g.tables.values()) {
            String n = squash(t.name);
            for (String tk : tokens) {
                String st = squash(tk);
                if (st.length() >= 4 && (n.contains(st) || t.columns.keySet().stream().anyMatch(c -> squash(c).equals(st)))) {
                    add(out, "tables:" + t.name, false, "테이블·컬럼 일치(" + tk + ")", g.tableFile(t) + ":" + t.line);
                }
            }
        }
        for (CodeGroup grp : g.codeGroups.values()) {
            for (String tk : tokens) {
                if (squash(tk).length() >= 4 && squash(grp.group).contains(squash(tk))) {
                    add(out, "codes:" + grp.group, false, "공통코드 그룹 일치(" + tk + ")", g.codeDataPath + ":" + grp.line);
                }
            }
        }

        inputFlow(out, tokens);

        // ---------------- 호출자 → 화면 역추적
        List<Candidate> snapshot = new ArrayList<>(out.values());
        for (Candidate c : snapshot) {
            boolean strong = c.enforced || c.reasons.stream().anyMatch(r -> r.startsWith("클래스명") || r.startsWith("SQL 구문"));
            if (!strong) {
                continue;
            }
            Set<String> starts = new LinkedHashSet<>();
            if (c.key.startsWith("sources:")) {
                JavaClass jc = g.classByPath(c.target());
                if (jc != null && !jc.isController()) {
                    jc.methods.keySet().forEach(m -> starts.add(jc.name + "#" + base(m)));
                }
            } else if (c.key.startsWith("sql:")) {
                starts.add(c.target().replace('.', '#'));
            }
            if (starts.isEmpty()) {
                continue;
            }
            for (String cm : reachingControllerMethods(starts)) {
                String[] p = cm.split("#");
                JavaClass ctl = g.classes.get(p[0]);
                add(out, "sources:" + ctl.path, false, "호출 역추적(" + c.target() + ")", ctl.path + ":" + methodLine(ctl, p[1]));
                for (String tpl : ctl.methodTemplates.getOrDefault(p[1], List.of())) {
                    String sid = index.screenOfTemplate(tpl);
                    if (sid != null) {
                        add(out, "screens:" + sid, false, "호출 역추적 " + cm + " → " + tpl, ctl.path + ":" + methodLine(ctl, p[1]));
                    }
                }
            }
        }
        companions(out);
        return ranked(out, tokens);
    }

    // ================================================================== 입력 흐름 (화면 입력 칸 → 받는 곳 → 입력 항목 정의)

    private static final Set<String> VALIDATIONS = Set.of("Size", "Length", "NotNull", "NotBlank", "NotEmpty", "Pattern", "Min", "Max", "Email",
            "Range", "Digits", "Positive", "PositiveOrZero", "Negative", "Past", "Future", "DecimalMin", "DecimalMax");

    /** 낱말이 구체적인가 — 그 낱말이 이름에 든 클래스가 몇 개 안 될 때. '회원(member)'처럼 어디에나 있는 낱말은 구체적이지 않다. */
    private boolean specific(String token) {
        String st = stem(token);
        long n = g.classes.values().stream().filter(c -> c.name.toLowerCase(Locale.ROOT).contains(st)).count();
        return n >= 1 && n <= 6;
    }

    /**
     * 입력 항목 하나가 지나가는 길을 후보로 올린다 — MyBatis 가 아닌 프로젝트(JPA)에서도 고칠 곳이 나오게 한다.
     * 컨트롤러가 받는 입력 타입(DTO)에 요청의 낱말과 같은 이름의 필드가 있으면:
     *   ① 그 필드 정의 (지금 걸린 검증 포함) ② 그 타입을 받는 컨트롤러 메서드 전부 (@Valid 로 검증하는지 포함)
     *   ③ 그 요청으로 보내는 화면의 같은 이름 입력 칸 (지금 걸린 제한 포함)
     * 요청에 그 타입을 가리키는 구체적인 낱말(signup 등)이 함께 있으면 필수 후보다 — 받는 곳 하나만 고치고 다른 길을 빠뜨리는 것을 막는다.
     */
    private void inputFlow(Map<String, Candidate> out, Set<String> tokens) {
        if (tokens.isEmpty()) {
            return;
        }
        // 입력 타입 → 받는 곳 [컨트롤러, 메서드, 검증 여부]
        Map<String, List<String[]>> receivers = new LinkedHashMap<>();
        for (JavaClass ctl : g.classes.values()) {
            if (!ctl.isController()) {
                continue;
            }
            ctl.methodParams.forEach((m, ps) -> ps.forEach(p -> {
                JavaClass type = g.classes.get(p.type());
                if (type != null && !"enum".equals(type.kind) && !type.isController()) {
                    boolean valid = p.annotations().contains("Valid") || p.annotations().contains("Validated");
                    receivers.computeIfAbsent(p.type(), k -> new ArrayList<>()).add(new String[] {ctl.name, m, valid ? "Y" : "N"});
                }
            }));
        }
        for (Map.Entry<String, List<String[]>> e : receivers.entrySet()) {
            JavaClass dto = g.classes.get(e.getKey());
            for (String f : dto.fieldTypes.keySet()) {
                if (f.startsWith("local:") || tokens.stream().noneMatch(t -> squash(t).equals(squash(f)))) {
                    continue;
                }
                String dn = dto.name.toLowerCase(Locale.ROOT);
                boolean named = tokens.stream().anyMatch(t -> !squash(t).equals(squash(f)) && dn.contains(stem(t)) && specific(t));
                List<String> rules = new ArrayList<>();
                for (String a : dto.fieldAnnotations.getOrDefault(f, List.of())) {
                    String an = a.replaceAll("^@(\\w+).*$", "$1");
                    if (VALIDATIONS.contains(an)) {
                        rules.add(a);
                    }
                }
                flow(out, "sources:" + dto.path, named, "입력 항목 " + dto.name + "." + f + " — 지금 검증 " + (rules.isEmpty() ? "없음" : String.join(" ", rules)),
                        dto.path + ":" + dto.fieldLines.getOrDefault(f, dto.line));
                Set<String> paths = new LinkedHashSet<>();
                for (String[] r : e.getValue()) {
                    JavaClass ctl = g.classes.get(r[0]);
                    List<String> maps = ctl.methodMappings.getOrDefault(r[1], List.of());
                    maps.forEach(mp -> paths.add(GraphBuilder.normalizePath(mp.substring(mp.indexOf(' ') + 1))));
                    flow(out, "sources:" + ctl.path, named, "입력을 받는 곳 " + ctl.name + "#" + base(r[1]) + (maps.isEmpty() ? "" : " (" + String.join(", ", maps) + ")")
                            + " — " + dto.name + " 을 " + ("Y".equals(r[2]) ? "@Valid 로 검증해 받음" : "검증 없이 받음(@Valid 없음)"), ctl.path + ":" + methodLine(ctl, r[1]));
                }
                for (Template t : g.templates.values()) {
                    for (CodeGraph.FormInput in : t.inputs) {
                        if (in.action() != null && paths.contains(in.action()) && squash(in.name()).equals(squash(f))) {
                            flow(out, t.screenId != null ? "screens:" + t.screenId : "sources:" + t.path, named,
                                    "입력 칸 name=" + in.name() + " (지금 제한 " + (in.attrs().isBlank() ? "없음" : in.attrs()) + ") → " + in.method() + " " + in.action(),
                                    t.path + ":" + in.line());
                        }
                    }
                }
            }
        }
    }

    /** 입력 흐름 후보 — 이유를 맨 앞에 두고 근거를 그 줄로 맞춘다. */
    private static void flow(Map<String, Candidate> out, String key, boolean enforced, String reason, String evidence) {
        Candidate c = out.computeIfAbsent(key, Candidate::new);
        boolean hadFlow = !c.reasons.isEmpty() && c.reasons.get(0).startsWith("입력");
        c.reasons.remove(reason);
        c.reasons.add(hadFlow ? 1 : 0, reason);
        if (!hadFlow && !c.enforced) {
            c.evidence = evidence;
        }
        if (enforced) {
            c.enforced = true;
        }
    }

    /** 관련도 순으로 — 필수, 입력 흐름, 구체적인 이름 일치, 흔한 낱말 일치 순. 같은 점수는 찾은 순서 그대로. */
    private List<Candidate> ranked(Map<String, Candidate> out, Set<String> tokens) {
        Map<String, Boolean> spec = new LinkedHashMap<>();
        tokens.forEach(t -> spec.put(t, specific(t)));
        Pattern tok = Pattern.compile("\\(([^)]*)\\)$");
        for (Candidate c : out.values()) {
            int s = c.enforced ? 1000 : 0;
            for (String r : c.reasons) {
                Matcher m = tok.matcher(r);
                boolean sp = m.find() && spec.getOrDefault(m.group(1), true);
                if (r.startsWith("입력")) {
                    s += 300;
                } else if (r.startsWith("클래스명 일치") || r.startsWith("SQL 구문")) {
                    s += sp ? 40 : 5;
                } else if (r.startsWith("화면명 일치") || r.startsWith("템플릿 일치") || r.startsWith("테이블·컬럼") || r.startsWith("공통코드")) {
                    s += sp ? 30 : 8;
                } else if (r.startsWith("필드명 일치")) {
                    s += sp ? 15 : 3;
                } else {
                    s += 10;
                }
            }
            c.score = s;
        }
        List<Candidate> list = new ArrayList<>(out.values());
        list.sort((a, b) -> Integer.compare(b.score, a.score));
        return list;
    }

    // ================================================================== 함께 바뀌는 파일 (실제 코드 검증에서 드러난 빈틈)

    private static final Pattern JPA_TABLE = Pattern.compile("@Table\\s*\\(\\s*name\\s*=\\s*\"(\\w+)\"");

    /**
     * 코드 그래프 밖에 있지만 함께 고쳐야 하는 파일을 후보로 올린다 — 실제 오픈소스(PetClinic) 실측에서 놓친 곳.
     * ① JPA 엔티티(@Table) 후보 → 매핑된 테이블도 후보
     * ② 후보 테이블을 정의하는 다른 DB용 스키마, 열 순서로 넣는 INSERT(열을 바꾸면 깨짐) → 필수 후보
     * ③ 화면이 후보이고 언어별 메시지 파일이 여럿이면 → 모두 필수 후보 (문구를 바꾸거나 더하면 키를 함께 맞춰야 함)
     * 필수 후보는 고칠 필요가 없으면 excluded 에 사유를 적어 넘기면 된다.
     */
    private void companions(Map<String, Candidate> out) {
        java.nio.file.Path root = g.sourceRoot;
        if (root == null) {
            return;
        }
        // ① 엔티티 → 테이블
        for (Candidate c : new ArrayList<>(out.values())) {
            if (!c.key.startsWith("sources:") || !c.target().endsWith(".java")) {
                continue;
            }
            List<String> lines = com.ripple.util.Files2.lines(root.resolve(c.target()));
            for (int i = 0; i < lines.size(); i++) {
                Matcher m = JPA_TABLE.matcher(lines.get(i));
                if (m.find()) {
                    String t = m.group(1).toUpperCase(Locale.ROOT);
                    if (g.tables.containsKey(t)) {
                        add(out, "tables:" + t, false, "엔티티 매핑 테이블(@Table " + m.group(1) + ")", c.target() + ":" + (i + 1));
                    }
                }
            }
        }
        java.nio.file.Path res = root.resolve("src/main/resources");
        if (!java.nio.file.Files.isDirectory(res)) {
            return;
        }
        List<java.nio.file.Path> sqls = new ArrayList<>();
        List<java.nio.file.Path> bundles = new ArrayList<>();
        try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.walk(res)) {
            s.filter(java.nio.file.Files::isRegularFile).sorted().forEach(p -> {
                String n = p.getFileName().toString();
                if (n.endsWith(".sql")) {
                    sqls.add(p);
                } else if (n.matches("messages(_[A-Za-z]{2}([_-][A-Za-z]{2})?)?\\.properties")) {
                    bundles.add(p);
                }
            });
        } catch (java.io.IOException e) {
            return;
        }
        // ② 다른 DB용 스키마 · 열 순서 INSERT
        String ddl = g.ddlPath;
        for (Candidate c : new ArrayList<>(out.values())) {
            if (!c.key.startsWith("tables:")) {
                continue;
            }
            String t = c.target();
            Pattern create = Pattern.compile("CREATE TABLE\\s+(IF NOT EXISTS\\s+)?`?" + t + "`?\\b", Pattern.CASE_INSENSITIVE);
            Pattern positional = Pattern.compile("INSERT\\s+(IGNORE\\s+)?INTO\\s+`?" + t + "`?\\s+VALUES", Pattern.CASE_INSENSITIVE);
            for (java.nio.file.Path p : sqls) {
                String rel = root.relativize(p).toString().replace('\\', '/');
                List<String> lines = com.ripple.util.Files2.lines(p);
                for (int i = 0; i < lines.size(); i++) {
                    if (!rel.equals(ddl) && create.matcher(lines.get(i)).find()) {
                        add(out, "sources:" + rel, true, "다른 DB용 스키마에도 " + t + " 정의 — 함께 맞춰야 함", rel + ":" + (i + 1));
                        break;
                    }
                    if (positional.matcher(lines.get(i)).find()) {
                        add(out, "sources:" + rel, true, t + " 를 열 순서로 넣는 INSERT — 열을 더하거나 바꾸면 깨짐", rel + ":" + (i + 1));
                        break;
                    }
                }
            }
        }
        // ③ 언어별 메시지 파일
        boolean screenTouched = out.keySet().stream().anyMatch(k -> k.startsWith("screens:"));
        if (screenTouched && bundles.size() > 1) {
            for (java.nio.file.Path p : bundles) {
                String rel = root.relativize(p).toString().replace('\\', '/');
                add(out, "sources:" + rel, true, "언어별 메시지 파일 " + bundles.size() + "개 중 하나 — 화면·검증 문구를 바꾸거나 더하면 모든 언어 파일의 키를 함께 맞춰야 함", rel + ":1");
            }
        }
    }

    private static String base(String methodKey) {
        int i = methodKey.indexOf('~');
        return i < 0 ? methodKey : methodKey.substring(0, i);
    }

    private static int methodLine(JavaClass c, String method) {
        int[] r = c.methods.get(method);
        return r == null ? c.line : r[0];
    }

    private static void add(Map<String, Candidate> out, String key, boolean enforced, String reason, String evidence) {
        Candidate c = out.computeIfAbsent(key, Candidate::new);
        if (enforced && !c.enforced) {
            c.enforced = true;
            c.evidence = evidence;
            c.reasons.add(0, reason);
        } else if (!c.reasons.contains(reason) && c.reasons.size() < 4) {
            c.reasons.add(reason);
        }
        if (c.evidence == null) {
            c.evidence = evidence;
        }
    }

    /** 값 집합의 값을 2개 이상 나열하는 위치. 한 위치가 여러 집합과 겹치면 가장 많이 겹치는 집합에만 귀속. */
    public Map<String, List<Occurrence>> listingSites(ValueSet vs) {
        Map<String, List<Occurrence>> bySite = new TreeMap<>();
        for (Occurrence o : g.occurrences) {
            if (o.kind().equals("ENUM_DEF") || o.kind().equals("CONST_REF")) {
                continue;
            }
            if (o.kind().equals("CHECK_VALUE") && vs.checks.stream().noneMatch(c -> o.site().equals("CHECK:" + c.name()))) {
                continue;
            }
            if (o.kind().equals("CODE_VALUE") && vs.codeGroups.stream().noneMatch(c -> o.site().equals("CODE:" + c.group))) {
                continue;
            }
            if (vs.enumClass != null && o.site().startsWith(vs.enumClass + "#")) {
                continue;
            }
            if (matches(vs, o)) {
                bySite.computeIfAbsent(o.site(), k -> new ArrayList<>()).add(o);
            }
        }
        Map<String, List<Occurrence>> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<Occurrence>> e : bySite.entrySet()) {
            int mine = distinct(vs, e.getValue());
            if (mine < 2) {
                continue;
            }
            boolean best = true;
            if (!e.getKey().startsWith("CHECK:") && !e.getKey().startsWith("CODE:")) {
                // 같은 값(예: SHIPPING)이 두 집합에 걸치면, 그 위치에서 더 많이 겹치는 집합에 귀속
                for (ValueSet other : g.valueSets) {
                    if (other == vs) {
                        continue;
                    }
                    boolean shared = e.getValue().stream().anyMatch(o -> matches(other, o));
                    if (!shared) {
                        continue;
                    }
                    List<Occurrence> os = new ArrayList<>();
                    for (Occurrence o : g.occurrences) {
                        if (o.site().equals(e.getKey()) && matches(other, o)) {
                            os.add(o);
                        }
                    }
                    if (distinct(other, os) > mine) {
                        best = false;
                        break;
                    }
                }
            }
            if (best) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    private static boolean matches(ValueSet vs, Occurrence o) {
        return vs.values.contains(o.value()) || vs.labels.containsKey(o.value());
    }

    private static String normalizeValue(ValueSet vs, String v) {
        return vs.labels.getOrDefault(v, v);
    }

    private static int distinct(ValueSet vs, Collection<Occurrence> occ) {
        Set<String> s = new HashSet<>();
        occ.forEach(o -> s.add(normalizeValue(vs, o.value())));
        return s.size();
    }

    /** 정책 상수의 값이 단위와 함께 문구·리터럴에 중복된 위치. */
    public List<Occurrence> policyDuplicates(ConstDef def) {
        List<Occurrence> out = new ArrayList<>();
        if (!def.numeric()) {
            return out;
        }
        List<String> units = unitsFor(def.name());
        if (units.isEmpty()) {
            return out;
        }
        long n = Long.parseLong(def.value());
        List<Pattern> forms = new ArrayList<>();
        for (String u : units) {
            for (String num : numberForms(n, u)) {
                forms.add(Pattern.compile("(?<![0-9,.])" + Pattern.quote(num) + "\\s?" + Pattern.quote(u)));
            }
        }
        for (Template t : g.templates.values()) {
            String key = t.screenId != null ? "screens:" + t.screenId : "sources:" + t.path;
            for (int i = 0; i < t.lines.size(); i++) {
                String text = GraphBuilder.visibleText(t.lines.get(i));
                for (Pattern p : forms) {
                    Matcher m = p.matcher(text);
                    if (m.find()) {
                        out.add(new Occurrence("POLICY_TEXT", t.path, i + 1, m.group().trim(), "TPL:" + t.rel, key));
                        break;
                    }
                }
            }
        }
        for (Occurrence o : g.occurrences) {
            if (!"STRING_LITERAL".equals(o.kind())) {
                continue;
            }
            for (Pattern p : forms) {
                Matcher m = p.matcher(o.value());
                if (m.find()) {
                    out.add(new Occurrence("POLICY_TEXT", o.file(), o.line(), m.group().trim(), o.site(), o.siteKey()));
                    break;
                }
            }
        }
        return out;
    }

    static List<String> unitsFor(String constName) {
        String n = constName.toUpperCase(Locale.ROOT);
        if (n.endsWith("DAYS")) {
            return List.of("일");
        }
        if (n.endsWith("AMOUNT") || n.endsWith("FEE") || n.endsWith("THRESHOLD") || n.endsWith("PRICE")) {
            return List.of("원");
        }
        if (n.endsWith("COUNT") || n.endsWith("TIMES")) {
            return List.of("회", "건", "개");
        }
        if (n.endsWith("RATE") || n.endsWith("PERCENT")) {
            return List.of("%");
        }
        if (n.endsWith("MINUTES")) {
            return List.of("분");
        }
        return List.of();
    }

    static List<String> numberForms(long n, String unit) {
        List<String> f = new ArrayList<>();
        f.add(String.format(Locale.ROOT, "%,d", n));
        f.add(Long.toString(n));
        if ("원".equals(unit) && n >= 10_000 && n % 10_000 == 0) {
            f.add((n / 10_000) + "만");
        }
        return f;
    }

    // ================================================================== 역추적

    /** 시작 메서드("Class#method")에 도달하는 컨트롤러 메서드 집합 (역방향 BFS, 깊이 5). */
    public Set<String> reachingControllerMethods(Set<String> starts) {
        Set<String> seen = new LinkedHashSet<>(starts);
        Deque<String[]> q = new ArrayDeque<>();
        starts.forEach(s -> q.add(new String[]{s, "0"}));
        Set<String> out = new LinkedHashSet<>();
        while (!q.isEmpty()) {
            String[] cur = q.poll();
            String[] p = cur[0].split("#");
            int depth = Integer.parseInt(cur[1]);
            JavaClass jc = g.classes.get(p[0]);
            if (jc != null && jc.isController() && depth > 0) {
                out.add(cur[0]);
            }
            if (depth >= 5) {
                continue;
            }
            // 인터페이스로 부르는 호출도 구현체에 닿은 것으로 본다 (memberService.signUp → MemberServiceImpl#signUp)
            Set<String> names = g.selfAndSupers(p[0]);
            for (CallEdge e : g.calls) {
                if (names.contains(e.toClass()) && e.toMethod().equals(p[1]) && !e.fromClass().equals(p[0])) {
                    String from = e.fromClass() + "#" + e.fromMethod();
                    if (seen.add(from)) {
                        q.add(new String[]{from, String.valueOf(depth + 1)});
                    }
                }
                // 인터페이스 구현체: 호출 대상이 인터페이스면 구현 클래스도 같은 메서드
            }
        }
        return out;
    }

    // ================================================================== 참조 찾기

    public record Ref(String key, String location, String detail) {
    }

    public List<Ref> findReferences(String symbol) {
        List<Ref> out = new ArrayList<>();
        if (symbol == null || symbol.isBlank()) {
            return out;
        }
        String sym = symbol.trim();
        String cls = sym;
        String method = null;
        if (sym.contains(".") || sym.contains("#")) {
            String[] p = sym.split("[.#]", 2);
            cls = p[0];
            method = p[1];
        }
        JavaClass jc = g.classes.get(cls);
        if (jc != null) {
            out.add(new Ref("sources:" + jc.path, jc.path + ":" + jc.line, "정의 (" + jc.kind + ")"));
            for (JavaClass other : g.classes.values()) {
                for (Map.Entry<String, String> f : other.fieldTypes.entrySet()) {
                    if (f.getValue().equals(jc.name) && !f.getKey().startsWith("local:") && other != jc) {
                        out.add(new Ref("sources:" + other.path, other.path + ":" + other.line, "필드 " + f.getKey() + " 로 보유"));
                    }
                }
            }
            Set<String> starts = new LinkedHashSet<>();
            for (CallEdge e : g.calls) {
                if (e.toClass().equals(jc.name) && (method == null || e.toMethod().equals(method)) && !e.fromClass().equals(jc.name)) {
                    JavaClass from = g.classes.get(e.fromClass());
                    if (from != null) {
                        out.add(new Ref("sources:" + from.path, from.path + ":" + e.line(),
                                "호출 " + e.fromClass() + "." + e.fromMethod() + " → " + e.toClass() + "." + e.toMethod()));
                    }
                    starts.add(e.toClass() + "#" + e.toMethod());
                }
            }
            if (method != null) {
                starts.add(jc.name + "#" + method);
            } else {
                jc.methods.keySet().forEach(m -> starts.add(jc.name + "#" + base(m)));
            }
            for (Occurrence o : g.occurrences) {
                if ("ENUM_REF".equals(o.kind()) && jc.enumConsts.stream().anyMatch(ec -> ec.name().equals(o.value()))
                        && o.site().split("#")[0].length() > 0 && !o.file().equals(jc.path)) {
                    out.add(new Ref(o.siteKey(), o.file() + ":" + o.line(), "enum 값 참조 " + jc.name + "." + o.value()));
                }
            }
            if (jc.isMapper()) {
                for (SqlStmt s : g.sql.values()) {
                    if (s.mapper.equals(jc.name) && (method == null || s.id.equals(method))) {
                        out.add(new Ref("sql:" + s.key(), s.file + ":" + s.line, s.type + " " + String.join(",", s.tables)));
                    }
                }
            }
            for (String cm : reachingControllerMethods(starts)) {
                String[] p = cm.split("#");
                JavaClass ctl = g.classes.get(p[0]);
                for (String tpl : ctl.methodTemplates.getOrDefault(p[1], List.of())) {
                    String sid = index.screenOfTemplate(tpl);
                    out.add(new Ref(sid != null ? "screens:" + sid : "sources:" + tpl, ctl.path + ":" + methodLine(ctl, p[1]),
                            "화면 역추적 " + cm + " → " + tpl));
                }
            }
            return dedupe(out);
        }
        ConstDef def = g.constant(sym);
        if (def != null) {
            JavaClass owner = g.classes.get(def.className());
            out.add(new Ref("sources:" + owner.path, owner.path + ":" + def.line(), "상수 정의 " + def.name() + " = " + def.value()));
            for (Occurrence o : g.occurrences) {
                if ("CONST_REF".equals(o.kind()) && o.value().equals(sym)) {
                    out.add(new Ref(o.siteKey(), o.file() + ":" + o.line(), "상수 참조 (" + o.site() + ")"));
                }
            }
            for (Occurrence o : policyDuplicates(def)) {
                out.add(new Ref(o.siteKey(), o.file() + ":" + o.line(), "같은 값 문구 \"" + o.value() + "\""));
            }
            return dedupe(out);
        }
        String up = sym.toUpperCase(Locale.ROOT);
        Table t = g.tables.get(up);
        if (t != null) {
            out.add(new Ref("tables:" + t.name, g.tableFile(t) + ":" + t.line, "테이블 정의"));
            for (SqlStmt s : g.sql.values()) {
                if (s.tables.contains(t.name)) {
                    out.add(new Ref("sql:" + s.key(), s.file + ":" + s.line, s.type + " 에서 사용"));
                }
            }
            return dedupe(out);
        }
        for (Table tb : g.tables.values()) {
            Integer ln = tb.columns.get(up);
            if (ln != null) {
                out.add(new Ref("tables:" + tb.name, g.tableFile(tb) + ":" + ln, "컬럼 " + tb.name + "." + up));
                for (SqlStmt s : g.sql.values()) {
                    if (s.columns.contains(tb.name + "." + up)) {
                        out.add(new Ref("sql:" + s.key(), s.file + ":" + s.line, s.type + " 에서 컬럼 사용"));
                    }
                }
            }
        }
        CodeGroup grp = g.codeGroups.get(up);
        if (grp != null) {
            out.add(new Ref("codes:" + grp.group, g.codeDataPath + ":" + grp.line, "공통코드 그룹 " + grp.codes));
        }
        ValueSet vs = g.valueSet(sym);
        if (vs != null) {
            if (vs.enumFile != null) {
                out.add(new Ref("sources:" + vs.enumFile, vs.enumFile + ":" + vs.enumLine, "값 집합 " + vs.describe()));
            }
            for (Map.Entry<String, List<Occurrence>> e : listingSites(vs).entrySet()) {
                Occurrence o = e.getValue().get(0);
                out.add(new Ref(o.siteKey(), o.file() + ":" + o.line(), "값 나열 위치 " + e.getKey()));
            }
        }
        for (Occurrence o : g.occurrences) {
            if (o.value().equals(sym) && !"CONST_REF".equals(o.kind())) {
                out.add(new Ref(o.siteKey(), o.file() + ":" + o.line(), o.kind() + " (" + o.site() + ")"));
            }
        }
        return dedupe(out);
    }

    private static List<Ref> dedupe(List<Ref> refs) {
        Map<String, Ref> m = new LinkedHashMap<>();
        refs.forEach(r -> m.putIfAbsent(r.key() + "|" + r.location() + "|" + r.detail(), r));
        return new ArrayList<>(m.values());
    }

    // ================================================================== 화면 단면

    public Map<String, Object> screenSlice(String screenId) {
        Map<String, Object> out = new LinkedHashMap<>();
        ArtifactIndex.Screen sc = index.screens.get(screenId);
        if (sc == null) {
            out.put("error", "없는 화면ID: " + screenId);
            return out;
        }
        out.put("screen", sc);
        Template t = g.templates.get(sc.template());
        out.put("template", t == null ? null : t.path);
        List<String> controllers = new ArrayList<>();
        Set<String> reached = new LinkedHashSet<>();
        for (JavaClass c : g.classes.values()) {
            for (Map.Entry<String, List<String>> e : c.methodTemplates.entrySet()) {
                if (e.getValue().contains(sc.template())) {
                    controllers.add(c.path + ":" + methodLine(c, e.getKey()) + " " + c.name + "." + e.getKey());
                    reached.addAll(forwardReach(c.name + "#" + e.getKey()));
                }
            }
        }
        // 이 화면의 폼이 보내는 요청을 받는 곳 — 화면을 여는 메서드와 다른 메서드일 때가 많다 (GET /signup 과 POST /register)
        List<String> inputs = new ArrayList<>();
        if (t != null) {
            Set<String> actions = new LinkedHashSet<>();
            for (CodeGraph.FormInput in : t.inputs) {
                inputs.add(t.path + ":" + in.line() + " name=" + in.name() + (in.attrs().isBlank() ? "" : " (" + in.attrs() + ")")
                        + (in.action() == null ? "" : " → " + in.method() + " " + in.action()));
                if (in.action() != null) {
                    actions.add(in.method() + " " + in.action());
                }
            }
            for (JavaClass c : g.classes.values()) {
                if (!c.isController()) {
                    continue;
                }
                for (Map.Entry<String, List<String>> e : c.methodMappings.entrySet()) {
                    for (String mp : e.getValue()) {
                        String http = mp.substring(0, mp.indexOf(' '));
                        String path = GraphBuilder.normalizePath(mp.substring(mp.indexOf(' ') + 1));
                        boolean hit = actions.stream().anyMatch(a -> a.substring(a.indexOf(' ') + 1).equals(path)
                                && (http.equals("ANY") || a.startsWith(http + " ")));
                        String line = c.path + ":" + methodLine(c, e.getKey()) + " " + c.name + "." + base(e.getKey()) + " — 폼이 보내는 " + mp + " 를 받음";
                        if (hit && !controllers.contains(line)) {
                            controllers.add(line);
                            reached.addAll(forwardReach(c.name + "#" + base(e.getKey())));
                        }
                    }
                }
            }
        }
        out.put("controllers", controllers);
        out.put("inputs", inputs);
        List<String> services = new ArrayList<>();
        List<String> sqls = new ArrayList<>();
        Set<String> tables = new LinkedHashSet<>();
        for (String r : reached) {
            String[] p = r.split("#");
            JavaClass jc = g.classes.get(p[0]);
            if (jc == null) {
                continue;
            }
            if (jc.isMapper()) {
                SqlStmt s = g.sql.get(p[0] + "." + p[1]);
                if (s != null) {
                    sqls.add(s.key() + " (" + s.file + ":" + s.line + ")");
                    tables.addAll(s.tables);
                }
            } else if (!jc.isController()) {
                // 소스에 적힌 메서드만 (롬복이 만드는 getter·builder 는 고칠 곳이 아니다). 리포지토리의 물려받은 메서드(save)는 남긴다
                boolean declared = p.length > 1 && jc.methods.keySet().stream().anyMatch(m -> base(m).equals(p[1]));
                if (declared || !jc.superTypeArgs.isEmpty()) {
                    services.add(jc.name + "." + p[1] + " (" + jc.path + ":" + methodLine(jc, p[1]) + ")");
                }
                // JPA 리포지토리면 다루는 엔티티의 테이블 (JpaRepository<Member, Long> → members)
                for (List<String> targs : jc.superTypeArgs.values()) {
                    JavaClass entity = targs.isEmpty() ? null : g.classes.get(targs.get(0));
                    if (entity != null && entity.isEntity()) {
                        tables.add((entity.tableName != null ? entity.tableName : GraphBuilder.snake(entity.name)).toUpperCase(Locale.ROOT));
                    }
                }
            }
        }
        out.put("services", services);
        out.put("sql", sqls);
        out.put("tables", tables);
        List<String> values = new ArrayList<>();
        if (t != null) {
            for (Occurrence o : g.occurrences) {
                if (o.file().equals(t.path) && (o.kind().equals("TEMPLATE_VALUE") || o.kind().equals("TEMPLATE_LABEL"))) {
                    values.add(o.file() + ":" + o.line() + " " + o.value());
                }
            }
            for (int i = 0; i < t.lines.size(); i++) {
                String text = GraphBuilder.visibleText(t.lines.get(i));
                if (text.matches(".*\\d[\\d,]*\\s?(원|일|%|회|분).*")) {
                    values.add(t.path + ":" + (i + 1) + " 문구: " + text.trim().replaceAll("\\s+", " "));
                }
            }
        }
        out.put("hardcoded", values);
        return out;
    }

    private Set<String> forwardReach(String start) {
        Set<String> seen = new LinkedHashSet<>();
        Deque<String> q = new ArrayDeque<>(List.of(start));
        while (!q.isEmpty() && seen.size() < 200) {
            String cur = q.poll();
            if (!seen.add(cur)) {
                continue;
            }
            String[] p = cur.split("#");
            for (CallEdge e : g.calls) {
                if (e.fromClass().equals(p[0]) && e.fromMethod().equals(p[1])) {
                    q.add(e.toClass() + "#" + e.toMethod());
                }
            }
            // 인터페이스의 메서드면 구현체의 같은 메서드로 이어 간다 (memberService.signUp → MemberServiceImpl#signUp)
            for (JavaClass c : g.classes.values()) {
                if (c.superTypes.contains(p[0]) && p.length > 1 && c.methods.keySet().stream().anyMatch(m -> base(m).equals(p[1]))) {
                    q.add(c.name + "#" + p[1]);
                }
            }
        }
        return seen;
    }

    // ================================================================== 토큰

    public Set<String> tokens(List<String> keywords) {
        Set<String> out = new LinkedHashSet<>();
        if (keywords == null) {
            return out;
        }
        for (String k : keywords) {
            if (k == null || k.isBlank()) {
                continue;
            }
            if (isAscii(k)) {
                String t = k.toLowerCase(Locale.ROOT).trim();
                if (t.length() >= 3 && !t.contains(" ")) {
                    out.add(t);
                }
            } else {
                for (Map.Entry<String, Object> e : terms.entrySet()) {
                    if (k.contains(e.getKey()) && e.getValue() instanceof List<?> l) {
                        for (Object o : l) {
                            String t = String.valueOf(o).toLowerCase(Locale.ROOT);
                            if (!t.contains(" ")) {
                                out.add(t);
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    private static boolean isAscii(String s) {
        return s.chars().allMatch(c -> c < 128);
    }

    /** 단순 어간: delivery → deliver (deliveries 와 맞추기 위해). */
    static String stem(String t) {
        return t.length() > 5 && t.endsWith("y") ? t.substring(0, t.length() - 1) : t;
    }

    static String squash(String s) {
        return s.toLowerCase(Locale.ROOT).replace("_", "");
    }

    public static List<String> checkValues(Check c) {
        return c.values();
    }
}
