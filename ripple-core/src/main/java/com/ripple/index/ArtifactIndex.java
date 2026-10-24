package com.ripple.index;

import com.ripple.spec.Spec;
import com.ripple.util.Xlsx;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 가상 산출물(xlsx) 색인: 요구사항 기준선, 화면설계서, 프로그램목록, 테이블정의서, TC, RTM. */
public final class ArtifactIndex {

    public record Requirement(String id, String category, String name, String text) {
    }

    public record Screen(String id, String name, String url, String template, String requirementId, String items) {
    }

    public record Program(String id, String name, String type, String path) {
    }

    public record TestCase(String id, String requirementId, String screenId, String name) {
    }

    public record RtmRow(String requirementId, List<String> screens, List<String> programs, List<String> tcs) {
    }

    public final Map<String, Requirement> requirements = new LinkedHashMap<>();
    public final Map<String, Screen> screens = new LinkedHashMap<>();
    public final Map<String, String> templateToScreen = new LinkedHashMap<>();
    public final Map<String, Program> programs = new LinkedHashMap<>();
    public final Map<String, String> pathToProgram = new LinkedHashMap<>();
    public final Map<String, Set<String>> tables = new LinkedHashMap<>();
    public final Map<String, TestCase> testCases = new LinkedHashMap<>();
    public final Map<String, RtmRow> rtm = new LinkedHashMap<>();

    public ArtifactIndex(Spec spec) {
        for (List<String> r : rows(spec, "requirements")) {
            requirements.put(c(r, 0), new Requirement(c(r, 0), c(r, 1), c(r, 2), c(r, 3)));
        }
        for (List<String> r : rows(spec, "screens")) {
            Screen s = new Screen(c(r, 0), c(r, 1), c(r, 2), c(r, 3), c(r, 4), c(r, 5));
            screens.put(s.id(), s);
            templateToScreen.put(s.template(), s.id());
        }
        for (List<String> r : rows(spec, "programs")) {
            Program p = new Program(c(r, 0), c(r, 1), c(r, 2), c(r, 3));
            programs.put(p.id(), p);
            pathToProgram.put(p.path(), p.id());
        }
        for (List<String> r : rows(spec, "tables")) {
            tables.computeIfAbsent(c(r, 0), k -> new LinkedHashSet<>()).add(c(r, 2));
        }
        for (List<String> r : rows(spec, "testcases")) {
            testCases.put(c(r, 0), new TestCase(c(r, 0), c(r, 1), c(r, 2), c(r, 3)));
        }
        for (List<String> r : rows(spec, "rtm")) {
            rtm.put(c(r, 0), new RtmRow(c(r, 0), split(c(r, 1)), split(c(r, 2)), split(c(r, 3))));
        }
    }

    private static List<List<String>> rows(Spec spec, String key) {
        List<List<String>> all = Xlsx.readFirstSheet(spec.artifact(key));
        List<List<String>> out = new ArrayList<>();
        for (int i = 1; i < all.size(); i++) {
            if (!c(all.get(i), 0).isEmpty()) {
                out.add(all.get(i));
            }
        }
        return out;
    }

    private static String c(List<String> r, int i) {
        return Xlsx.cell(r, i);
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isBlank()) {
            return out;
        }
        Arrays.stream(s.split(",")).map(String::trim).filter(x -> !x.isEmpty()).forEach(out::add);
        return out;
    }

    /** 템플릿 경로(templates/ 이후) → 화면ID. */
    public String screenOfTemplate(String templateRel) {
        return templateToScreen.get(templateRel);
    }

    public List<TestCase> tcsOfScreen(String screenId) {
        return testCases.values().stream().filter(t -> screenId.equals(t.screenId())).toList();
    }

    public List<TestCase> tcsOfRequirement(String reqId) {
        return testCases.values().stream().filter(t -> reqId.equals(t.requirementId())).toList();
    }

    public String summary() {
        return String.format("요구사항 %d, 화면 %d, 프로그램 %d, 테이블 %d, TC %d, RTM %d",
                requirements.size(), screens.size(), programs.size(), tables.size(), testCases.size(), rtm.size());
    }
}
