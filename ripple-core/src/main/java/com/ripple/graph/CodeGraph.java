package com.ripple.graph;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 정적 분석 그래프 — Java·Mapper XML·템플릿·DDL·공통코드를 하나로 묶는다. */
public final class CodeGraph {

    public static final class JavaClass {
        public String name;
        public String path;
        public String kind = "class";
        public final List<String> annotations = new ArrayList<>();
        public final Map<String, String> fieldTypes = new LinkedHashMap<>();
        public final Map<String, int[]> methods = new LinkedHashMap<>();
        public final List<EnumConst> enumConsts = new ArrayList<>();
        public final Map<String, ConstDef> constants = new LinkedHashMap<>();
        public final Map<String, List<String>> methodTemplates = new LinkedHashMap<>();
        public int line;
        public int lineCount;

        public boolean isController() {
            return annotations.stream().anyMatch(a -> a.endsWith("Controller"));
        }

        public boolean isMapper() {
            return annotations.contains("Mapper");
        }
    }

    public record EnumConst(String name, String label, int line) {
    }

    public record ConstDef(String className, String name, String value, boolean numeric, int line) {
    }

    public record CallEdge(String fromClass, String fromMethod, String toClass, String toMethod, int line) {
    }

    /** 값·상수·리터럴 출현 위치. site 는 같은 '나열 위치'를 묶는 키. */
    public record Occurrence(String kind, String file, int line, String value, String site, String siteKey) {
    }

    public static final class SqlStmt {
        public String mapper;
        public String id;
        public String type;
        public String file;
        public int line;
        public int endLine;
        public String text = "";
        public final Set<String> tables = new LinkedHashSet<>();
        public final Set<String> columns = new LinkedHashSet<>();
        public final List<String> includes = new ArrayList<>();

        public String key() {
            return mapper + "." + id;
        }
    }

    public static final class Template {
        public String rel;
        public String path;
        public String screenId;
        public List<String> lines = new ArrayList<>();
        public final Set<String> fields = new LinkedHashSet<>();
    }

    public record Check(String name, String table, String column, List<String> values, int line) {
    }

    public static final class Table {
        public String name;
        public int line;
        public final Map<String, Integer> columns = new LinkedHashMap<>();
        public final List<Check> checks = new ArrayList<>();
    }

    public static final class CodeGroup {
        public String group;
        public int line;
        public final Map<String, String> codes = new LinkedHashMap<>();
        public final Map<String, Integer> codeLines = new LinkedHashMap<>();
    }

    public static final class ValueSet {
        public String id;
        public String enumClass;
        public String enumFile;
        public int enumLine;
        public final List<String> values = new ArrayList<>();
        public final Map<String, String> labels = new LinkedHashMap<>();
        public final List<Check> checks = new ArrayList<>();
        public final List<CodeGroup> codeGroups = new ArrayList<>();

        public String describe() {
            List<String> parts = new ArrayList<>();
            if (enumClass != null) {
                parts.add(enumClass);
            }
            checks.forEach(c -> parts.add(c.name()));
            codeGroups.forEach(g -> parts.add(g.group));
            return String.join(" = ", parts);
        }
    }

    public Path sourceRoot;
    public final Map<String, JavaClass> classes = new LinkedHashMap<>();
    public final Map<String, SqlStmt> sql = new LinkedHashMap<>();
    public final Map<String, Template> templates = new LinkedHashMap<>();
    public final Map<String, Table> tables = new LinkedHashMap<>();
    public final Map<String, CodeGroup> codeGroups = new LinkedHashMap<>();
    public final List<ValueSet> valueSets = new ArrayList<>();
    public final List<Occurrence> occurrences = new ArrayList<>();
    public final List<CallEdge> calls = new ArrayList<>();
    public final List<String> otherFiles = new ArrayList<>();
    public String ddlPath;
    public String codeDataPath;
    public long buildMillis;

    public int methodCount() {
        return classes.values().stream().mapToInt(c -> c.methods.size()).sum();
    }

    public ValueSet valueSet(String name) {
        if (name == null) {
            return null;
        }
        for (ValueSet v : valueSets) {
            if (name.equalsIgnoreCase(v.id) || name.equalsIgnoreCase(v.enumClass)
                    || v.checks.stream().anyMatch(c -> c.name().equalsIgnoreCase(name))
                    || v.codeGroups.stream().anyMatch(g -> g.group.equalsIgnoreCase(name))) {
                return v;
            }
        }
        return null;
    }

    public ConstDef constant(String name) {
        for (JavaClass c : classes.values()) {
            ConstDef d = c.constants.get(name);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    public JavaClass classByPath(String path) {
        return classes.values().stream().filter(c -> c.path.equals(path)).findFirst().orElse(null);
    }

    public String stats() {
        return String.format("클래스 %d, 메서드 %d, 호출 %d, SQL %d, 화면 템플릿 %d, 테이블 %d, 값 집합 %d, 출현 위치 %d",
                classes.size(), methodCount(), calls.size(), sql.size(), templates.size(), tables.size(),
                valueSets.size(), occurrences.size());
    }
}
