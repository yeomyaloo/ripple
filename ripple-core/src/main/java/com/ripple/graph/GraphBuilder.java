package com.ripple.graph;

import com.ripple.graph.CodeGraph.Check;
import com.ripple.graph.CodeGraph.CodeGroup;
import com.ripple.graph.CodeGraph.ConstDef;
import com.ripple.graph.CodeGraph.EnumConst;
import com.ripple.graph.CodeGraph.JavaClass;
import com.ripple.graph.CodeGraph.Occurrence;
import com.ripple.graph.CodeGraph.SqlStmt;
import com.ripple.graph.CodeGraph.Table;
import com.ripple.graph.CodeGraph.Template;
import com.ripple.graph.CodeGraph.ValueSet;
import com.ripple.index.ArtifactIndex;
import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LineMap;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.lang.model.element.Modifier;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * 정적 분석 그래프 빌더. 외부 라이브러리 없이 JDK 내장 javac 파서(com.sun.source)로 구문 트리를 만들고,
 * Mapper XML·템플릿·DDL·공통코드는 텍스트로 분석한다.
 */
public final class GraphBuilder {
    private static final Pattern TABLE_REF = Pattern.compile("\\b(TB_[A-Z0-9_]+)\\b");
    private static final Pattern SQL_LITERAL = Pattern.compile("'([^'\\s%]{1,40})'");
    private static final Pattern TPL_VALUE = Pattern.compile("(?:value=\"([A-Z][A-Z0-9_]+)\")|(?:'([A-Z][A-Z0-9_]+)')");
    private static final Pattern TPL_FIELD = Pattern.compile("\\*\\{(\\w+)}|\\$\\{\\w+\\.(\\w+)}");
    private static final Pattern CHECK = Pattern.compile(
            "CONSTRAINT\\s+(\\w+)\\s+CHECK\\s*\\(\\s*(\\w+)\\s+IN\\s*\\(([^)]*)\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CODE_INSERT = Pattern.compile(
            "INSERT INTO (\\w+) \\([^)]*\\) VALUES \\('([^']*)', '([^']*)', '([^']*)'", Pattern.CASE_INSENSITIVE);

    private final Spec spec;
    private final ArtifactIndex index;
    private final CodeGraph g = new CodeGraph();

    public GraphBuilder(Spec spec, ArtifactIndex index) {
        this.spec = spec;
        this.index = index;
    }

    public CodeGraph build() {
        long t0 = System.currentTimeMillis();
        g.sourceRoot = spec.sourceRoot();
        parseJava();
        resolveMemberRefs();
        parseDdl();
        entityTables();
        parseCodes();
        parseMappers();
        parseTemplates();
        buildValueSets();
        collectOtherFiles();
        g.buildMillis = System.currentTimeMillis() - t0;
        return g;
    }

    private String rel(Path p) {
        return Files2.slash(g.sourceRoot.relativize(p));
    }

    private List<Path> walk(Path dir, String suffix) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> p.toString().endsWith(suffix)).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ================================================================== Java

    /** 멤버 선택(X.Y) 원시 기록 — 클래스 정보가 다 모인 뒤 enum 참조/상수 참조로 해석한다. */
    private record RawSelect(String file, int line, String owner, String member, String site, String className) {
    }

    private final List<RawSelect> rawSelects = new ArrayList<>();

    private void parseJava() {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("JDK 의 javac 를 찾을 수 없습니다. JRE 가 아닌 JDK 17 이상으로 실행하세요.");
        }
        List<Path> files = walk(g.sourceRoot.resolve(spec.projectPath("javaRoot")), ".java");
        if (files.isEmpty()) {
            return;   // 자바 소스가 없는 폴더 — 빈 그래프 (javac 는 파일이 없으면 오류를 낸다)
        }
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(d -> { }, Locale.KOREA, StandardCharsets.UTF_8)) {
            Iterable<? extends JavaFileObject> objs = fm.getJavaFileObjectsFromPaths(files);
            JavacTask task = (JavacTask) compiler.getTask(null, fm, d -> { }, List.of("-proc:none"), null, objs);
            Trees trees = Trees.instance(task);
            SourcePositions pos = trees.getSourcePositions();
            for (CompilationUnitTree unit : task.parse()) {
                Path file = Path.of(unit.getSourceFile().toUri());
                String rel = rel(file);
                int lineCount = Files2.lines(file).size();
                new JavaScanner(unit, pos, rel, lineCount).scan(unit, null);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private final class JavaScanner extends TreeScanner<Void, Void> {
        private final CompilationUnitTree unit;
        private final SourcePositions pos;
        private final LineMap lines;
        private final String file;
        private final int lineCount;
        private final Deque<JavaClass> classStack = new ArrayDeque<>();
        private String method = "<init>";

        JavaScanner(CompilationUnitTree unit, SourcePositions pos, String file, int lineCount) {
            this.unit = unit;
            this.pos = pos;
            this.lines = unit.getLineMap();
            this.file = file;
            this.lineCount = lineCount;
        }

        private int line(Tree t) {
            long p = pos.getStartPosition(unit, t);
            return p < 0 ? 0 : (int) lines.getLineNumber(p);
        }

        private int endLine(Tree t) {
            long p = pos.getEndPosition(unit, t);
            return p < 0 ? 0 : (int) lines.getLineNumber(p);
        }

        private JavaClass cur() {
            return classStack.peek();
        }

        private String site() {
            return cur() == null ? file : cur().name + "#" + method;
        }

        @Override
        public Void visitClass(ClassTree node, Void v) {
            JavaClass c = new JavaClass();
            c.name = node.getSimpleName().toString();
            c.path = file;
            c.line = line(node);
            c.lineCount = lineCount;
            switch (node.getKind()) {
                case ENUM -> c.kind = "enum";
                case INTERFACE -> c.kind = "interface";
                default -> c.kind = "class";
            }
            for (AnnotationTree a : node.getModifiers().getAnnotations()) {
                String an = simple(a.getAnnotationType().toString());
                c.annotations.add(an);
                if (an.equals("RequestMapping")) {
                    c.mappingPrefix = firstString(a);
                } else if (an.equals("Table")) {
                    c.tableName = named(a, "name");
                }
            }
            addSuper(c, node.getExtendsClause());
            node.getImplementsClause().forEach(t -> addSuper(c, t));
            g.classes.putIfAbsent(c.name, c);
            classStack.push(c);
            String saved = method;
            method = "<class>";
            for (Tree member : node.getMembers()) {
                if (member instanceof VariableTree vt) {
                    visitField(c, vt);
                }
            }
            super.visitClass(node, v);
            method = saved;
            classStack.pop();
            return null;
        }

        private void addSuper(JavaClass c, Tree t) {
            if (t == null) {
                return;
            }
            if (t instanceof ParameterizedTypeTree pt) {
                String raw = simple(pt.getType().toString());
                c.superTypes.add(raw);
                List<String> args = new ArrayList<>();
                pt.getTypeArguments().forEach(a -> args.add(simple(a.toString())));
                c.superTypeArgs.put(raw, args);
            } else {
                c.superTypes.add(simple(t.toString()));
            }
        }

        private void visitField(JavaClass c, VariableTree vt) {
            String name = vt.getName().toString();
            c.fieldLines.putIfAbsent(name, line(vt));
            for (AnnotationTree a : vt.getModifiers().getAnnotations()) {
                String text = a.toString().replaceAll("@(?:\\w+\\.)+", "@").replaceAll("\\s+", " ");
                c.fieldAnnotations.computeIfAbsent(name, k -> new ArrayList<>()).add(text);
                String an = simple(a.getAnnotationType().toString());
                if (an.equals("Column") || an.equals("JoinColumn")) {
                    String col = named(a, "name");
                    if (col != null) {
                        c.columnOf.put(name, col);
                    }
                }
            }
            ExpressionTree init = vt.getInitializer();
            if ("enum".equals(c.kind) && init instanceof NewClassTree nc
                    && simple(nc.getIdentifier().toString()).equals(c.name)) {
                String label = null;
                for (ExpressionTree arg : nc.getArguments()) {
                    if (arg instanceof LiteralTree lt && lt.getValue() instanceof String s) {
                        label = s;
                        break;
                    }
                }
                c.enumConsts.add(new EnumConst(name, label, line(vt)));
                g.occurrences.add(new Occurrence("ENUM_DEF", file, line(vt), name, c.name + "#<enum>", "sources:" + file));
                return;
            }
            Set<Modifier> flags = vt.getModifiers().getFlags();
            String type = typeName(vt.getType());
            if (type != null) {
                c.fieldTypes.put(name, type);
            }
            if (flags.contains(Modifier.STATIC) && flags.contains(Modifier.FINAL) && init instanceof LiteralTree lt
                    && lt.getValue() != null) {
                Object val = lt.getValue();
                boolean numeric = val instanceof Number;
                c.constants.put(name, new ConstDef(c.name, name, String.valueOf(val), numeric, line(vt)));
            }
        }

        @Override
        public Void visitMethod(MethodTree node, Void v) {
            String saved = method;
            method = node.getName().toString();
            JavaClass c = cur();
            if (c != null) {
                String key = method;
                int n = 2;
                while (c.methods.containsKey(key)) {
                    key = method + "~" + n++;
                }
                c.methods.put(key, new int[]{line(node), endLine(node)});
                List<CodeGraph.Param> params = new ArrayList<>();
                for (VariableTree p : node.getParameters()) {
                    List<String> ans = new ArrayList<>();
                    p.getModifiers().getAnnotations().forEach(a -> ans.add(simple(a.getAnnotationType().toString())));
                    String type = typeName(p.getType());
                    params.add(new CodeGraph.Param(type == null ? "" : type, p.getName().toString(), ans));
                }
                c.methodParams.put(key, params);
                for (AnnotationTree a : node.getModifiers().getAnnotations()) {
                    String an = simple(a.getAnnotationType().toString());
                    if (an.endsWith("Mapping")) {
                        String http = an.equals("RequestMapping") ? "ANY" : an.replace("Mapping", "").toUpperCase(Locale.ROOT);
                        c.methodMappings.computeIfAbsent(key, k -> new ArrayList<>()).add(http + " " + joinPath(c.mappingPrefix, firstString(a)));
                    }
                }
            }
            super.visitMethod(node, v);
            method = saved;
            return null;
        }

        @Override
        public Void visitVariable(VariableTree node, Void v) {
            JavaClass c = cur();
            if (c != null && !"<class>".equals(method)) {
                String type = typeName(node.getType());
                if (type != null) {
                    c.fieldTypes.putIfAbsent("local:" + method + ":" + node.getName(), type);
                }
            }
            return super.visitVariable(node, v);
        }

        @Override
        public Void visitCase(CaseTree node, Void v) {
            for (ExpressionTree e : node.getExpressions()) {
                String val = null;
                if (e instanceof IdentifierTree id) {
                    val = id.getName().toString();
                } else if (e instanceof LiteralTree lt && lt.getValue() != null) {
                    val = String.valueOf(lt.getValue());
                }
                if (val != null) {
                    g.occurrences.add(new Occurrence("SWITCH_CASE", file, line(e), val, site(), "sources:" + file));
                }
            }
            return super.visitCase(node, v);
        }

        @Override
        public Void visitLiteral(LiteralTree node, Void v) {
            if (node.getValue() instanceof String s && cur() != null) {
                g.occurrences.add(new Occurrence("STRING_LITERAL", file, line(node), s, site(), "sources:" + file));
            }
            return super.visitLiteral(node, v);
        }

        @Override
        public Void visitMemberSelect(MemberSelectTree node, Void v) {
            if (node.getExpression() instanceof IdentifierTree id && cur() != null) {
                rawSelects.add(new RawSelect(file, line(node), id.getName().toString(), node.getIdentifier().toString(),
                        site(), cur().name));
            }
            return super.visitMemberSelect(node, v);
        }

        @Override
        public Void visitMethodInvocation(MethodInvocationTree node, Void v) {
            JavaClass c = cur();
            if (c != null) {
                ExpressionTree sel = node.getMethodSelect();
                if (sel instanceof MemberSelectTree ms && ms.getExpression() instanceof IdentifierTree recv) {
                    String r = recv.getName().toString();
                    String type = c.fieldTypes.get(r);
                    if (type == null) {
                        type = c.fieldTypes.get("local:" + method + ":" + r);
                    }
                    if (type == null && Character.isUpperCase(r.charAt(0))) {
                        type = r;
                    }
                    if (type != null) {
                        g.calls.add(new CodeGraph.CallEdge(c.name, method, type, ms.getIdentifier().toString(), line(node)));
                    }
                } else if (sel instanceof IdentifierTree id) {
                    g.calls.add(new CodeGraph.CallEdge(c.name, method, c.name, id.getName().toString(), line(node)));
                }
            }
            return super.visitMethodInvocation(node, v);
        }

        @Override
        public Void visitReturn(ReturnTree node, Void v) {
            JavaClass c = cur();
            if (c != null && node.getExpression() instanceof LiteralTree lt && lt.getValue() instanceof String s
                    && c.annotations.contains("Controller") && !s.contains(":")) {
                c.methodTemplates.computeIfAbsent(method, k -> new ArrayList<>()).add(s + ".html");
            }
            return super.visitReturn(node, v);
        }
    }

    private static final Pattern ANN_STRING = Pattern.compile("\"([^\"]*)\"");

    /** 애너테이션의 첫 문자열 인자 — @PostMapping("/register"), @RequestMapping(value = "/auth") */
    private static String firstString(AnnotationTree a) {
        Matcher m = ANN_STRING.matcher(a.toString());
        return m.find() ? m.group(1) : "";
    }

    /** 애너테이션의 이름 붙은 문자열 인자 — @Table(name = "members") 의 name. 없으면 null */
    private static String named(AnnotationTree a, String key) {
        Matcher m = Pattern.compile("\\b" + key + "\\s*=\\s*\"([^\"]*)\"").matcher(a.toString());
        return m.find() ? m.group(1) : null;
    }

    static String joinPath(String prefix, String path) {
        String p = ("/" + (prefix == null ? "" : prefix) + "/" + (path == null ? "" : path)).replaceAll("/+", "/");
        return p.length() > 1 && p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }

    /** 경로를 견줄 수 있게 — 경로 변수({id}, ${x})는 * 로, 타임리프 @{…}(…) 는 벗긴다 */
    public static String normalizePath(String raw) {
        String s = raw == null ? "" : raw.strip();
        if (s.startsWith("@{") && s.endsWith("}")) {
            s = s.substring(2, s.length() - 1);
        }
        // 경로 변수의 값 목록 "(id=${x})" 은 경로가 아니다
        s = s.replaceAll("\\$?\\{[^}]*}", "*");
        int cut = s.indexOf('(');
        if (cut >= 0) {
            s = s.substring(0, cut);
        }
        cut = s.indexOf('?');
        if (cut >= 0) {
            s = s.substring(0, cut);
        }
        return joinPath("", s);
    }

    public static String snake(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
    }

    private static String simple(String s) {
        int i = s.lastIndexOf('.');
        return i < 0 ? s : s.substring(i + 1);
    }

    private static String typeName(Tree t) {
        if (t == null) {
            return null;
        }
        if (t instanceof ParameterizedTypeTree pt) {
            String raw = simple(pt.getType().toString());
            if ((raw.equals("List") || raw.equals("Set") || raw.equals("Collection")) && pt.getTypeArguments().size() == 1) {
                return simple(pt.getTypeArguments().get(0).toString());
            }
            return raw;
        }
        String s = t.toString();
        if (s.isEmpty() || !Character.isUpperCase(simple(s).charAt(0))) {
            return null;
        }
        return simple(s);
    }

    private void resolveMemberRefs() {
        for (RawSelect r : rawSelects) {
            JavaClass owner = g.classes.get(r.owner());
            if (owner == null) {
                continue;
            }
            if ("enum".equals(owner.kind) && owner.enumConsts.stream().anyMatch(e -> e.name().equals(r.member()))) {
                g.occurrences.add(new Occurrence("ENUM_REF", r.file(), r.line(), r.member(), r.site(), "sources:" + r.file()));
            } else if (owner.constants.containsKey(r.member())) {
                g.occurrences.add(new Occurrence("CONST_REF", r.file(), r.line(), r.member(), r.site(), "sources:" + r.file()));
            }
        }
    }

    // ================================================================== DDL · 공통코드

    private void parseDdl() {
        Path ddl = g.sourceRoot.resolve(spec.projectPath("ddl"));
        g.ddlPath = rel(ddl);
        // DDL 파일이 없는 프로젝트(JPA 가 테이블을 만드는 경우)도 분석한다 — 테이블은 엔티티에서 읽는다 (entityTables)
        List<String> lines = Files.isRegularFile(ddl) ? Files2.lines(ddl) : List.of();
        Table cur = null;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            int no = i + 1;
            Matcher ct = Pattern.compile("CREATE TABLE\\s+(?:IF NOT EXISTS\\s+)?[`\"]?(\\w+)", Pattern.CASE_INSENSITIVE).matcher(line);
            if (ct.find()) {
                cur = new Table();
                cur.name = ct.group(1).toUpperCase(Locale.ROOT);
                cur.line = no;
                g.tables.put(cur.name, cur);
                continue;
            }
            if (cur == null) {
                continue;
            }
            if (line.startsWith(")")) {
                cur = null;
                continue;
            }
            Matcher ck = CHECK.matcher(line);
            if (ck.find()) {
                List<String> values = new ArrayList<>();
                for (String s : ck.group(3).split(",")) {
                    values.add(s.trim().replace("'", ""));
                }
                Check c = new Check(ck.group(1), cur.name, ck.group(2), values, no);
                cur.checks.add(c);
                for (String val : values) {
                    g.occurrences.add(new Occurrence("CHECK_VALUE", g.ddlPath, no, val, "CHECK:" + c.name(), "tables:" + cur.name));
                }
                continue;
            }
            if (!line.isEmpty() && !line.startsWith("--")) {
                // 소문자로 쓴 DDL, 한 줄에 컬럼 여러 개도 읽는다
                for (String seg : line.split(",(?![^(]*\\))")) {
                    String col = seg.trim().split("\\s+")[0].replace("`", "").replace("\"", "").toUpperCase(Locale.ROOT);
                    if (col.matches("[A-Z_][A-Z_0-9]*") && !DDL_WORDS.contains(col)) {
                        cur.columns.putIfAbsent(col, no);
                    }
                }
            }
        }
    }

    private static final Set<String> DDL_WORDS = Set.of("CONSTRAINT", "PRIMARY", "FOREIGN", "UNIQUE", "KEY", "INDEX", "CHECK", "CREATE", "REFERENCES", "ON");
    private static final Set<String> NOT_COLUMN = Set.of("OneToMany", "ManyToMany", "Transient");

    /**
     * JPA 엔티티에서 테이블을 읽는다 — DDL 에 그 테이블이 없을 때만 (DDL 이 있으면 DDL 이 정본).
     * 이름은 @Table(name)·@Column(name) 을 따르고, 없으면 클래스·필드 이름을 밑줄 표기로 바꾼 것. 근거 줄은 엔티티 파일의 줄이다.
     */
    private void entityTables() {
        for (JavaClass c : g.classes.values()) {
            if (!c.isEntity()) {
                continue;
            }
            String name = (c.tableName != null ? c.tableName : snake(c.name)).toUpperCase(Locale.ROOT);
            if (g.tables.containsKey(name)) {
                continue;
            }
            Table t = new Table();
            t.name = name;
            t.line = c.line;
            t.file = c.path;
            for (String f : c.fieldTypes.keySet()) {
                if (f.startsWith("local:") || c.constants.containsKey(f)
                        || c.fieldAnnotations.getOrDefault(f, List.of()).stream().anyMatch(a -> NOT_COLUMN.stream().anyMatch(n -> a.startsWith("@" + n)))) {
                    continue;
                }
                String col = c.columnOf.containsKey(f) ? c.columnOf.get(f) : snake(f);
                t.columns.putIfAbsent(col.toUpperCase(Locale.ROOT), c.fieldLines.getOrDefault(f, c.line));
            }
            g.tables.put(name, t);
        }
    }

    private void parseCodes() {
        String dataRel = spec.projectPath("commonCodeData");
        String codeTable = spec.projectPath("commonCodeTable");
        if (dataRel == null || dataRel.isBlank() || codeTable == null || codeTable.isBlank()) {
            return;   // 공통코드 파일·테이블을 적지 않은 프로젝트 — 코드값 영향은 찾지 않는다
        }
        Path data = g.sourceRoot.resolve(dataRel);
        g.codeDataPath = rel(data);
        List<String> lines = Files.isRegularFile(data) ? Files2.lines(data) : List.of();
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = CODE_INSERT.matcher(lines.get(i));
            if (m.find() && m.group(1).equalsIgnoreCase(codeTable)) {
                CodeGroup grp = g.codeGroups.computeIfAbsent(m.group(2), k -> new CodeGroup());
                if (grp.group == null) {
                    grp.group = m.group(2);
                    grp.line = i + 1;
                }
                grp.codes.put(m.group(3), m.group(4));
                grp.codeLines.put(m.group(3), i + 1);
                g.occurrences.add(new Occurrence("CODE_VALUE", g.codeDataPath, i + 1, m.group(3), "CODE:" + grp.group,
                        "codes:" + grp.group));
            }
        }
    }

    // ================================================================== Mapper XML

    private void parseMappers() {
        for (Path p : walk(g.sourceRoot.resolve(spec.projectPath("mapperDir")), ".xml")) {
            String rel = rel(p);
            List<String> lines = Files2.lines(p);
            Document doc = parseXml(Files2.read(p));
            Element root = doc.getDocumentElement();
            String ns = root.getAttribute("namespace");
            String mapper = simple(ns);
            java.util.Map<String, String> fragments = new java.util.LinkedHashMap<>();
            List<Element> stmts = new ArrayList<>();
            NodeList children = root.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                if (children.item(i) instanceof Element e) {
                    stmts.add(e);
                    if ("sql".equals(e.getTagName())) {
                        fragments.put(e.getAttribute("id"), flatText(e, fragments));
                    }
                }
            }
            for (Element e : stmts) {
                SqlStmt s = new SqlStmt();
                s.mapper = mapper;
                s.id = e.getAttribute("id");
                s.type = e.getTagName();
                s.file = rel;
                s.line = findLine(lines, "id=\"" + s.id + "\"", 0);
                s.endLine = findLine(lines, "</" + s.type + ">", s.line - 1);
                if (s.endLine == 0) {
                    s.endLine = s.line;
                }
                s.text = flatText(e, fragments);
                collectIncludes(e, s.includes);
                Matcher tm = TABLE_REF.matcher(s.text.toUpperCase(Locale.ROOT));
                while (tm.find()) {
                    s.tables.add(tm.group(1));
                }
                String upper = s.text.toUpperCase(Locale.ROOT);
                for (String t : s.tables) {
                    Table table = g.tables.get(t);
                    if (table != null) {
                        for (String col : table.columns.keySet()) {
                            if (Pattern.compile("\\b" + col + "\\b").matcher(upper).find()) {
                                s.columns.add(t + "." + col);
                            }
                        }
                    }
                }
                for (int ln = s.line; ln <= s.endLine && ln <= lines.size(); ln++) {
                    Matcher lm = SQL_LITERAL.matcher(lines.get(ln - 1));
                    while (lm.find()) {
                        g.occurrences.add(new Occurrence("SQL_LITERAL", rel, ln, lm.group(1), "SQL:" + s.key(), "sql:" + s.key()));
                    }
                }
                g.sql.put(s.key(), s);
            }
        }
    }

    private static Document parseXml(String xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setValidating(false);
            f.setNamespaceAware(false);
            f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            f.setExpandEntityReferences(false);
            return f.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        } catch (Exception e) {
            throw new IllegalArgumentException("Mapper XML 파싱 실패: " + e.getMessage(), e);
        }
    }

    private static String flatText(Element e, java.util.Map<String, String> fragments) {
        StringBuilder sb = new StringBuilder();
        NodeList ch = e.getChildNodes();
        for (int i = 0; i < ch.getLength(); i++) {
            Node n = ch.item(i);
            if (n instanceof Element c) {
                if ("include".equals(c.getTagName())) {
                    sb.append(' ').append(fragments.getOrDefault(c.getAttribute("refid"), "")).append(' ');
                } else {
                    sb.append(' ').append(flatText(c, fragments)).append(' ');
                }
            } else if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
                sb.append(n.getNodeValue());
            }
        }
        return sb.toString();
    }

    private static void collectIncludes(Element e, List<String> out) {
        NodeList inc = e.getElementsByTagName("include");
        for (int i = 0; i < inc.getLength(); i++) {
            out.add(((Element) inc.item(i)).getAttribute("refid"));
        }
    }

    private static int findLine(List<String> lines, String needle, int from) {
        for (int i = Math.max(0, from); i < lines.size(); i++) {
            if (lines.get(i).contains(needle)) {
                return i + 1;
            }
        }
        return 0;
    }

    // ================================================================== 템플릿

    private void parseTemplates() {
        Path dir = g.sourceRoot.resolve(spec.projectPath("templateDir"));
        for (Path p : walk(dir, ".html")) {
            Template t = new Template();
            t.rel = Files2.slash(dir.relativize(p));
            t.path = rel(p);
            t.screenId = index.screenOfTemplate(t.rel);
            t.lines = Files2.lines(p);
            String key = t.screenId != null ? "screens:" + t.screenId : "sources:" + t.path;
            String action = null;
            String formMethod = "GET";
            for (int i = 0; i < t.lines.size(); i++) {
                String line = t.lines.get(i);
                // 폼과 입력 칸 — 어느 요청으로 보내는 어떤 이름의 칸인가
                if (line.contains("<form")) {
                    StringBuilder tag = new StringBuilder(line.substring(line.indexOf("<form")));
                    for (int j = i + 1; j < t.lines.size() && j <= i + 5 && tag.indexOf(">") < 0; j++) {
                        tag.append(' ').append(t.lines.get(j));
                    }
                    Matcher a = FORM_ACTION.matcher(tag);
                    action = a.find() ? normalizePath(a.group(1)) : null;
                    Matcher fm = FORM_METHOD.matcher(tag);
                    formMethod = fm.find() ? fm.group(1).toUpperCase(Locale.ROOT) : "GET";
                }
                Matcher in = INPUT_TAG.matcher(line);
                while (in.find()) {
                    String attrs = in.group(1);
                    Matcher nm = INPUT_NAME.matcher(attrs);
                    if (nm.find()) {
                        String name = nm.group(1) != null ? nm.group(1) : nm.group(2);
                        List<String> limits = new ArrayList<>();
                        Matcher lm = INPUT_LIMIT.matcher(attrs);
                        while (lm.find()) {
                            limits.add(lm.group(2) == null ? lm.group(1) : lm.group(1) + "=" + lm.group(2));
                        }
                        t.inputs.add(new CodeGraph.FormInput(name, i + 1, action, formMethod, String.join(" ", limits)));
                    }
                }
                if (line.contains("</form>")) {
                    action = null;
                    formMethod = "GET";
                }
                Matcher m = TPL_VALUE.matcher(line);
                while (m.find()) {
                    String v = m.group(1) != null ? m.group(1) : m.group(2);
                    g.occurrences.add(new Occurrence("TEMPLATE_VALUE", t.path, i + 1, v, "TPL:" + t.rel, key));
                }
                Matcher f = TPL_FIELD.matcher(line);
                while (f.find()) {
                    t.fields.add((f.group(1) != null ? f.group(1) : f.group(2)).toLowerCase(Locale.ROOT));
                }
            }
            g.templates.put(t.rel, t);
        }
    }

    private static final Pattern FORM_ACTION = Pattern.compile("(?:th:)?action\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern FORM_METHOD = Pattern.compile("\\bmethod\\s*=\\s*\"(\\w+)\"");
    private static final Pattern INPUT_TAG = Pattern.compile("<(?:input|select|textarea)\\b([^>]*)");
    private static final Pattern INPUT_NAME = Pattern.compile("(?:\\bname\\s*=\\s*\"([^\"]+)\")|(?:th:field\\s*=\\s*\"\\*\\{(\\w+)}\")");
    private static final Pattern INPUT_LIMIT = Pattern.compile("\\b(required|minlength|maxlength|pattern|min|max)\\b(?:\\s*=\\s*\"([^\"]*)\")?");

    /** 템플릿 한 줄에서 태그를 걷어낸 화면 문구. */
    public static String visibleText(String line) {
        return line.replaceAll("<[^>]*>", " ");
    }

    // ================================================================== 값 집합

    private void buildValueSets() {
        for (JavaClass c : g.classes.values()) {
            if ("enum".equals(c.kind) && c.enumConsts.size() >= 2) {
                ValueSet vs = new ValueSet();
                vs.id = c.name;
                vs.enumClass = c.name;
                vs.enumFile = c.path;
                vs.enumLine = c.line;
                for (EnumConst e : c.enumConsts) {
                    vs.values.add(e.name());
                    if (e.label() != null) {
                        vs.labels.put(e.label(), e.name());
                    }
                }
                g.valueSets.add(vs);
            }
        }
        for (Table t : g.tables.values()) {
            for (Check ck : t.checks) {
                ValueSet best = bestOverlap(ck.values());
                if (best != null) {
                    best.checks.add(ck);
                } else if (ck.values().size() >= 2) {
                    ValueSet vs = new ValueSet();
                    vs.id = ck.name();
                    vs.values.addAll(ck.values());
                    vs.checks.add(ck);
                    g.valueSets.add(vs);
                }
            }
        }
        for (CodeGroup grp : g.codeGroups.values()) {
            ValueSet best = bestOverlap(new ArrayList<>(grp.codes.keySet()));
            if (best != null) {
                best.codeGroups.add(grp);
                grp.codes.forEach((code, name) -> best.labels.putIfAbsent(name, code));
            } else if (grp.codes.size() >= 2) {
                ValueSet vs = new ValueSet();
                vs.id = grp.group;
                vs.values.addAll(grp.codes.keySet());
                grp.codes.forEach((code, name) -> vs.labels.put(name, code));
                vs.codeGroups.add(grp);
                g.valueSets.add(vs);
            }
        }
        literalValueSets();
        // 화면 문구 속 라벨(예: "골드") 출현 — 값 집합이 정해진 뒤 기록
        for (Template t : g.templates.values()) {
            String key = t.screenId != null ? "screens:" + t.screenId : "sources:" + t.path;
            for (int i = 0; i < t.lines.size(); i++) {
                String text = visibleText(t.lines.get(i));
                for (ValueSet vs : g.valueSets) {
                    for (Map.Entry<String, String> lab : vs.labels.entrySet()) {
                        if (lab.getKey().length() >= 2 && text.contains(lab.getKey())) {
                            g.occurrences.add(new Occurrence("TEMPLATE_LABEL", t.path, i + 1, lab.getKey(), "TPL:" + t.rel, key));
                        }
                    }
                }
            }
        }
    }

    private static final Set<String> LITERAL_KINDS = Set.of("STRING_LITERAL", "SWITCH_CASE", "TEMPLATE_VALUE", "SQL_LITERAL");
    private static final Pattern CODE_LIKE = Pattern.compile("[A-Z][A-Z0-9_]{1,30}");

    /**
     * enum·CHECK·공통코드가 없는 프로젝트 — 값이 `"GOLD".equals(...)`, 화면의 선택 항목처럼 문자열로만 흩어져 있다.
     * 같은 값 2개 이상을 두 곳 이상이 함께 나열하면 값 집합으로 본다 (한 곳에만 있는 나열은 우연일 수 있어 보지 않는다).
     * 이미 알려진 집합의 값은 건드리지 않는다.
     */
    private void literalValueSets() {
        Map<String, Set<String>> bySite = new java.util.TreeMap<>();
        for (Occurrence o : g.occurrences) {
            if (!LITERAL_KINDS.contains(o.kind()) || !CODE_LIKE.matcher(o.value()).matches()) {
                continue;
            }
            if (g.valueSets.stream().anyMatch(vs -> vs.values.contains(o.value()) || vs.labels.containsKey(o.value()))) {
                continue;
            }
            bySite.computeIfAbsent(o.site(), k -> new java.util.TreeSet<>()).add(o.value());
        }
        List<Set<String>> sites = new ArrayList<>();
        bySite.values().stream().filter(s -> s.size() >= 2).forEach(sites::add);
        boolean[] used = new boolean[sites.size()];
        for (int i = 0; i < sites.size(); i++) {
            if (used[i]) {
                continue;
            }
            used[i] = true;
            Set<String> all = new java.util.TreeSet<>(sites.get(i));
            List<Set<String>> members = new ArrayList<>(List.of(sites.get(i)));
            boolean grew = true;
            while (grew) {
                grew = false;
                for (int j = 0; j < sites.size(); j++) {
                    if (used[j]) {
                        continue;
                    }
                    Set<String> inter = new HashSet<>(sites.get(j));
                    inter.retainAll(all);
                    if (inter.size() >= 2) {
                        used[j] = true;
                        members.add(sites.get(j));
                        all.addAll(sites.get(j));
                        grew = true;
                    }
                }
            }
            // 두 곳 이상에 나온 값만 집합의 값이다
            List<String> shared = new ArrayList<>();
            for (String v : all) {
                if (members.stream().filter(m -> m.contains(v)).count() >= 2) {
                    shared.add(v);
                }
            }
            if (members.size() >= 2 && shared.size() >= 2) {
                ValueSet vs = new ValueSet();
                vs.literal = true;
                vs.id = "문자열값(" + String.join("·", shared) + ")";
                vs.values.addAll(shared);
                g.valueSets.add(vs);
            }
        }
    }

    private ValueSet bestOverlap(List<String> values) {
        ValueSet best = null;
        int bestN = 1;
        for (ValueSet vs : g.valueSets) {
            if (vs.enumClass == null) {
                continue;
            }
            Set<String> inter = new HashSet<>(vs.values);
            inter.retainAll(values);
            if (inter.size() > bestN) {
                best = vs;
                bestN = inter.size();
            }
        }
        return best;
    }

    private void collectOtherFiles() {
        Set<String> known = new LinkedHashSet<>();
        g.classes.values().forEach(c -> known.add(c.path));
        try (Stream<Path> s = Files.walk(g.sourceRoot)) {
            s.filter(Files::isRegularFile)
                    .map(this::rel)
                    .filter(r -> !r.startsWith("target/") && !known.contains(r))
                    .sorted()
                    .forEach(g.otherFiles::add);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
