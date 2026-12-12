package com.ripple.deliverable;

import com.ripple.util.Yaml;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 산출물 양식 설정 — 저장소 최상위의 deliverables.yaml (없으면 기본 양식 그대로).
 * 문서 제목, 구역의 순서·제목·포함 여부, 표의 열 순서·머리글·포함 여부를 바꾼다. 내용은 바꾸지 않는다.
 * 분석 규칙이 아니므로 ripple-spec 밖에 둔다 (규칙 지문에 영향 없음).
 *
 * <pre>
 * cutover:
 *   title: 운영 반영 계획서
 *   sections:                 # 적은 순서대로, 적지 않은 구역은 빠진다
 *     - {key: schedule, title: "가. 일정"}
 *     - {key: targets}
 *   columns:                  # 표 키 → 열 목록. 적지 않은 표는 기본 그대로
 *     items:
 *       - {key: target, label: 대상 파일}
 *       - {key: change}
 * </pre>
 */
public final class Layout {
    public static final String FILE = "deliverables.yaml";
    private final Map<String, Object> config;
    /** 프로젝트 폴더 — 등록한 양식을 함께 본다 (설정만 따로 준 경우는 null) */
    private Path root;

    private Layout(Map<String, Object> config) {
        this.config = config;
    }

    public static Layout load(Path root) {
        Path f = root.resolve(FILE);
        Layout l = new Layout(Files.exists(f) ? Yaml.read(f) : Map.of());
        l.root = root;
        return l;
    }

    public static Layout of(Map<String, Object> config) {
        return new Layout(config);
    }

    /**
     * 테스트 결과서에 화면 캡처를 증적으로 요구하는가 — testResult.capture: required (test 에 적어도 된다).
     * 양식에 캡처 칸이 있을 때만 켠다. 기본은 요구하지 않음 (성공·실패 결과만).
     */
    public boolean captureRequired() {
        // 등록한 테스트 결과서 양식에 캡처 칸이 있었으면 그 프로젝트는 캡처를 요구한다
        if (root != null) {
            TemplateRegistry reg = TemplateRegistry.load(root);
            if (reg.captureRequired("testResult") || reg.captureRequired("test")) {
                return true;
            }
        }
        for (String type : new String[] {"testResult", "test"}) {
            String v = Yaml.str(config.get(type), "capture");
            if (v != null) {
                return "required".equalsIgnoreCase(v.strip());
            }
        }
        return false;
    }

    public void apply(Doc d) {
        Object raw = config.get(d.type);
        if (!(raw instanceof Map<?, ?>) && root != null) {
            // deliverables.yaml 에 적지 않았으면, 등록한 엑셀 양식에서 뽑아 둔 구역·열 구성을 따른다
            Path reg = TemplateRegistry.load(root).layoutFor(d.type);
            if (reg != null) {
                raw = Yaml.read(reg).get(d.type);
            }
        }
        if (!(raw instanceof Map<?, ?> doc)) {
            return;
        }
        String title = Yaml.str(doc, "title");
        if (title != null && !title.isBlank()) {
            d.title = title;
        }
        List<Object> sections = Yaml.list(doc, "sections");
        if (!sections.isEmpty()) {
            Map<String, Doc.Section> byKey = new LinkedHashMap<>();
            d.sections.forEach(s -> byKey.put(s.key, s));
            List<Doc.Section> out = new ArrayList<>();
            for (Object o : sections) {
                String key = Yaml.str(o, "key");
                Doc.Section s = byKey.get(key);
                if (s == null) {
                    throw new IllegalArgumentException(FILE + " — " + d.type + " 에 없는 구역: " + key + " (가능: " + String.join(", ", byKey.keySet()) + ")");
                }
                String t = Yaml.str(o, "title");
                if (t != null && !t.isBlank()) {
                    s.title = t;
                }
                out.add(s);
            }
            d.sections.clear();
            d.sections.addAll(out);
        }
        Object cols = doc.get("columns");
        if (cols instanceof Map<?, ?> byTable) {
            Map<String, Doc.Table> tables = new LinkedHashMap<>();
            d.sections.forEach(s -> s.tables.forEach(t -> tables.put(t.key, t)));
            for (Map.Entry<?, ?> e : byTable.entrySet()) {
                Doc.Table t = tables.get(String.valueOf(e.getKey()));
                if (t == null) {
                    // 설정에서 뺀 구역의 표일 수 있으므로 문서 전체 표 이름과 대조하지 않고 넘어간다
                    continue;
                }
                if (e.getValue() instanceof List<?> list) {
                    columns(d, t, list);
                }
            }
        }
    }

    private static void columns(Doc d, Doc.Table t, List<?> list) {
        List<Integer> pick = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        List<String> headers = new ArrayList<>();
        for (Object o : list) {
            String key = o instanceof Map<?, ?> ? Yaml.str(o, "key") : String.valueOf(o);
            int i = t.columnKeys.indexOf(key);
            if (i < 0) {
                throw new IllegalArgumentException(FILE + " — " + d.type + " 의 표 " + t.key + " 에 없는 열: " + key + " (가능: " + String.join(", ", t.columnKeys) + ")");
            }
            String label = o instanceof Map<?, ?> ? Yaml.str(o, "label") : null;
            pick.add(i);
            keys.add(key);
            headers.add(label == null || label.isBlank() ? t.headers.get(i) : label);
        }
        if (pick.isEmpty()) {
            return;
        }
        List<List<String>> rows = new ArrayList<>();
        for (List<String> r : t.rows) {
            List<String> x = new ArrayList<>();
            pick.forEach(i -> x.add(r.get(i)));
            rows.add(x);
        }
        t.columnKeys = keys;
        t.headers = headers;
        t.rows = rows;
    }

    /** 지금 문서의 구역·표·열 키를 설정 파일 모양으로 적어 준다 (양식을 바꿀 때 베껴 쓰는 출발점). */
    public static String describe(Doc d) {
        StringBuilder b = new StringBuilder(d.type).append(":\n  title: \"").append(d.title.replace("\"", "'")).append("\"\n  sections:\n");
        for (Doc.Section s : d.sections) {
            b.append("    - {key: ").append(s.key).append(", title: \"").append(s.title).append("\"}\n");
        }
        b.append("  columns:\n");
        for (Doc.Section s : d.sections) {
            for (Doc.Table t : s.tables) {
                b.append("    ").append(t.key).append(":\n");
                for (int i = 0; i < t.columnKeys.size(); i++) {
                    b.append("      - {key: ").append(t.columnKeys.get(i)).append(", label: \"").append(t.headers.get(i)).append("\"}\n");
                }
            }
        }
        return b.toString();
    }
}
