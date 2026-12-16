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

    /** 경로를 견줄 수 있게 — 역슬래시는 슬래시로, 앞의 ./ 와 / 는 뗀다. 내용을 추측해 바꾸지는 않는다. */
    public static String normPath(String path) {
        String p = path == null ? "" : path.strip().replace('\\', '/');
        while (p.startsWith("./") || p.startsWith("/")) {
            p = p.substring(p.startsWith("./") ? 2 : 1);
        }
        return p;
    }

    /** 소스 경로 → 프로그램 번호. 프로그램 목록에 역슬래시나 ./ 로 적혀 있어도 같은 파일이면 찾는다. 없으면 null. */
    public String programOf(String path) {
        if (path == null) {
            return null;
        }
        String id = pathToProgram.get(path);
        return id != null ? id : pathToProgram.get(normPath(path));
    }
    public final Map<String, Set<String>> tables = new LinkedHashMap<>();
    public final Map<String, TestCase> testCases = new LinkedHashMap<>();
    public final Map<String, RtmRow> rtm = new LinkedHashMap<>();
    /** 인터페이스 정의서 — 외부 연계 (선택 산출물). */
    public final Map<String, Interface> interfaces = new LinkedHashMap<>();
    /** 배치 작업 목록 (선택 산출물). */
    public final Map<String, BatchJob> batches = new LinkedHashMap<>();
    /** 투입 실적(타임시트) — 과거 CR 별 역할 MD (선택 산출물). */
    public final List<TimesheetRow> timesheet = new ArrayList<>();

    public record Interface(String id, String name, String direction, String partner, String method, String cycle,
                            List<String> programs, List<String> batches, List<String> firewalls, String note) {
    }

    public record BatchJob(String id, String name, String cycle, String server, List<String> programs, String requirementId,
                           List<String> interfaces, String note) {
    }

    public record TimesheetRow(String crId, String date, String person, String role, double md) {
    }

    /** 2차 고도화 기능 목록 — 정액 계약에서 빼서 맞출 기능 후보 (선택 산출물). */
    /** dependsOn: 이 기능이 동작하려면 먼저 있어야 하는 기능(선행 기능) ID. */
    public record BacklogItem(String id, String category, String name, String priority, String status, double md,
                              List<String> requirements, String note, List<String> dependsOn) {
        public BacklogItem(String id, String category, String name, String priority, String status, double md,
                           List<String> requirements, String note) {
            this(id, category, name, priority, status, md, requirements, note, List.of());
        }
    }

    public final Map<String, BacklogItem> backlog = new LinkedHashMap<>();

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
            pathToProgram.putIfAbsent(normPath(p.path()), p.id());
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
        for (List<String> r : optionalRows(spec, "interfaces")) {
            interfaces.put(c(r, 0), new Interface(c(r, 0), c(r, 1), c(r, 2), c(r, 3), c(r, 4), c(r, 5), split(c(r, 6)), split(c(r, 7)),
                    split(c(r, 8)), c(r, 9)));
        }
        for (List<String> r : optionalRows(spec, "batches")) {
            batches.put(c(r, 0), new BatchJob(c(r, 0), c(r, 1), c(r, 2), c(r, 3), split(c(r, 4)), c(r, 5), split(c(r, 6)), c(r, 7)));
        }
        for (List<String> r : optionalRows(spec, "timesheet")) {
            double md;
            try {
                md = Double.parseDouble(c(r, 4));
            } catch (NumberFormatException e) {
                continue;
            }
            timesheet.add(new TimesheetRow(c(r, 0), c(r, 1), c(r, 2), c(r, 3), md));
        }
        for (List<String> r : optionalRows(spec, "backlog")) {
            double md;
            try {
                md = Double.parseDouble(c(r, 5));
            } catch (NumberFormatException e) {
                continue;
            }
            backlog.put(c(r, 0), new BacklogItem(c(r, 0), c(r, 1), c(r, 2), c(r, 3), c(r, 4), md, split(c(r, 6)), c(r, 7), split(c(r, 8))));
        }
    }

    /** project.yaml 에 없거나 파일이 없으면 빈 목록 (선택 산출물). */
    private static List<List<String>> optionalRows(Spec spec, String key) {
        String rel = com.ripple.util.Yaml.str(com.ripple.util.Yaml.map(spec.project, "artifacts"), key);
        if (rel == null || !java.nio.file.Files.isRegularFile(spec.root.resolve(rel))) {
            return List.of();
        }
        return rows(spec, key);
    }

    private static List<List<String>> rows(Spec spec, String key) {
        // 기준 산출물을 아직 넣지 않은 프로젝트(새로 만든 프로젝트)도 열린다 — 없는 것은 빈 것으로 본다
        String rel = com.ripple.util.Yaml.str(com.ripple.util.Yaml.map(spec.project, "artifacts"), key);
        if (rel == null || !java.nio.file.Files.isRegularFile(spec.root.resolve(rel))) {
            return List.of();
        }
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
        return String.format("요구사항 %d, 화면 %d, 프로그램 %d, 테이블 %d, TC %d, RTM %d", requirements.size(), screens.size(),
                programs.size(), tables.size(), testCases.size(), rtm.size())
                + (interfaces.isEmpty() ? "" : ", 인터페이스 " + interfaces.size()) + (batches.isEmpty() ? "" : ", 배치 " + batches.size())
                + (timesheet.isEmpty() ? "" : ", 타임시트 " + timesheet.size() + "행")
                + (backlog.isEmpty() ? "" : ", 2차 기능 " + backlog.size());
    }
}
