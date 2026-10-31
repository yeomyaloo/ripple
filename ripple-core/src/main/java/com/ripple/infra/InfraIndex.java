package com.ripple.infra;

import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Yaml;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 운영 환경 구성 목록(sample-infra/inventory.yaml) 색인 — 서버·구성요소·방화벽 정책·점검 시간.
 * 항목마다 정의 줄 번호를 기억해 인프라 영향의 근거(파일:줄)로 쓴다. 근거 경로는 infra 루트 기준.
 */
public final class InfraIndex {
    public record Server(String id, String env, String role, String host, String zone, String group, String replica,
                         List<String> components, List<String> apps, int line) {
        /** 이중화되어 있으면 한 대씩 돌아가며 작업할 수 있다(서비스 중단 없음). */
        public boolean redundant() {
            return group != null && !group.isBlank() && !"null".equals(group);
        }

        public boolean hasReplica() {
            return replica != null && !replica.isBlank() && !"null".equals(replica);
        }
    }

    public record Component(String id, String name, String type, String version, String eos, String license,
                            List<String> aliases, String config, boolean appCoupled, String appFile, int restartMinutes,
                            int upgradeMinutes, int line) {
    }

    public record NetRule(String id, String env, String from, String to, String port, String purpose, int line) {
    }

    public record Hit(String kind, String id, String label, String evidence, Map<String, Object> detail) {
    }

    public final Path root;
    public final String inventoryRel;
    public final Map<String, Object> raw;
    public final Map<String, Server> servers = new LinkedHashMap<>();
    public final Map<String, Component> components = new LinkedHashMap<>();
    public final Map<String, NetRule> network = new LinkedHashMap<>();
    public final Map<String, Object> maintenance;
    private final Map<String, Integer> lineCounts = new LinkedHashMap<>();

    /** 인프라 설정이 없으면(project.yaml 의 infra 없음) 빈 색인. */
    public InfraIndex(Spec spec) {
        Map<String, Object> cfg = Yaml.map(spec.project, "infra");
        String rootRel = Yaml.str(cfg, "root");
        this.inventoryRel = Yaml.str(cfg, "inventory") == null ? "inventory.yaml" : Yaml.str(cfg, "inventory");
        this.root = rootRel == null ? null : spec.root.resolve(rootRel);
        Path inv = root == null ? null : root.resolve(inventoryRel);
        if (inv == null || !Files.isRegularFile(inv)) {
            this.raw = Map.of();
            this.maintenance = Map.of();
            return;
        }
        this.raw = Yaml.read(inv);
        this.maintenance = Yaml.map(raw, "maintenance");
        Map<String, Integer> lines = idLines(Files2.lines(inv));
        for (Object o : Yaml.list(raw, "servers")) {
            String id = Yaml.str(o, "id");
            servers.put(id, new Server(id, Yaml.str(o, "env"), Yaml.str(o, "role"), Yaml.str(o, "host"), Yaml.str(o, "zone"),
                    Yaml.str(o, "group"), Yaml.str(o, "replica"), Yaml.strings(o, "components"), Yaml.strings(o, "apps"),
                    lines.getOrDefault(id, 1)));
        }
        for (Object o : Yaml.list(raw, "components")) {
            String id = Yaml.str(o, "id");
            components.put(id, new Component(id, Yaml.str(o, "name"), Yaml.str(o, "type"), Yaml.str(o, "version"),
                    Yaml.str(o, "eos"), Yaml.str(o, "license"), Yaml.strings(o, "aliases"), Yaml.str(o, "config"),
                    Boolean.parseBoolean(Yaml.str(o, "appCoupled")), Yaml.str(o, "appFile"), (int) Yaml.num(o, "restartMinutes", 0),
                    (int) Yaml.num(o, "upgradeMinutes", 0), lines.getOrDefault(id, 1)));
        }
        for (Object o : Yaml.list(raw, "network")) {
            String id = Yaml.str(o, "id");
            network.put(id, new NetRule(id, Yaml.str(o, "env"), Yaml.str(o, "from"), Yaml.str(o, "to"), Yaml.str(o, "port"),
                    Yaml.str(o, "purpose"), lines.getOrDefault(id, 1)));
        }
    }

    private static Map<String, Integer> idLines(List<String> lines) {
        Map<String, Integer> out = new LinkedHashMap<>();
        Pattern p = Pattern.compile("^\\s*-\\s*id:\\s*\"?([A-Za-z0-9_\\-]+)\"?\\s*$");
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = p.matcher(lines.get(i));
            if (m.find()) {
                out.putIfAbsent(m.group(1), i + 1);
            }
        }
        return out;
    }

    public boolean present() {
        return root != null && !servers.isEmpty();
    }

    // ------------------------------------------------------------------ 조회

    public boolean exists(String kind, String id) {
        if (id == null) {
            return false;
        }
        return switch (kind) {
            case "SERVER" -> servers.containsKey(id);
            case "COMPONENT" -> components.containsKey(id);
            case "NETWORK" -> network.containsKey(id);
            default -> false;
        };
    }

    /** 정의 줄 근거 — "inventory.yaml:줄". */
    public String evidence(String kind, String id) {
        int line = switch (kind) {
            case "SERVER" -> servers.containsKey(id) ? servers.get(id).line() : 0;
            case "COMPONENT" -> components.containsKey(id) ? components.get(id).line() : 0;
            case "NETWORK" -> network.containsKey(id) ? network.get(id).line() : 0;
            default -> 0;
        };
        return line == 0 ? null : inventoryRel + ":" + line;
    }

    /** 구성요소가 설치된 서버 (환경 필터 — 비우면 전체). */
    public List<Server> serversWith(String componentId, List<String> envs) {
        List<Server> out = new ArrayList<>();
        for (Server s : servers.values()) {
            if (s.components().contains(componentId) && (envs == null || envs.isEmpty() || envs.contains(s.env()))) {
                out.add(s);
            }
        }
        return out;
    }

    /** 낱말(업무 말·별칭·ID·이름)로 구성요소 찾기. */
    public List<Component> componentsMatching(String text) {
        List<Component> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        String t = text.toLowerCase(Locale.ROOT);
        for (Component c : components.values()) {
            boolean hit = t.contains(c.id().toLowerCase(Locale.ROOT));
            for (String a : c.aliases()) {
                if (hit) {
                    break;
                }
                String al = a.toLowerCase(Locale.ROOT);
                hit = al.length() >= 2 && t.contains(al);
            }
            if (hit) {
                out.add(c);
            }
        }
        return out;
    }

    /** 도구용 검색 — id 정확히, 또는 query 낱말이 id·이름·별칭·용도·호스트에 포함. */
    public List<Hit> search(String id, String query, String env) {
        List<Hit> out = new ArrayList<>();
        String q = query == null ? null : query.toLowerCase(Locale.ROOT).strip();
        for (Server s : servers.values()) {
            if ((env == null || env.equals(s.env())) && match(id, q, s.id(), s.role(), s.host(), s.zone(), s.group(),
                    String.join(" ", s.components()), String.join(" ", s.apps()))) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("env", s.env());
                d.put("role", s.role());
                d.put("host", s.host());
                d.put("redundancy", s.redundant() ? "이중화(" + s.group() + ") — 한 대씩 작업, 서비스 중단 없음"
                        : s.hasReplica() ? "단독 + 대기 서버 " + s.replica() + " (전환 시 짧은 중단)" : "단독 — 작업 중 서비스 중단");
                d.put("components", s.components());
                d.put("apps", s.apps());
                out.add(new Hit("SERVER", s.id(), s.env() + " " + s.role() + " " + s.host(), evidence("SERVER", s.id()), d));
            }
        }
        for (Component c : components.values()) {
            if (match(id, q, c.id(), c.name(), c.type(), c.version(), String.join(" ", c.aliases()))) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("type", c.type());
                d.put("version", c.version());
                d.put("eos", c.eos());
                d.put("license", c.license());
                d.put("appCoupled", c.appCoupled());
                if (c.appFile() != null) {
                    d.put("appFile", "sample-project " + c.appFile());
                }
                if (c.config() != null) {
                    d.put("config", c.config());
                }
                List<String> on = new ArrayList<>();
                serversWith(c.id(), env == null ? List.of() : List.of(env)).forEach(s -> on.add(s.id()));
                d.put("installedOn", on);
                out.add(new Hit("COMPONENT", c.id(), c.name() + " " + c.version(), evidence("COMPONENT", c.id()), d));
            }
        }
        for (NetRule r : network.values()) {
            if ((env == null || env.equals(r.env())) && match(id, q, r.id(), r.from(), r.to(), r.purpose(), r.port())) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("env", r.env());
                d.put("from", r.from());
                d.put("to", r.to());
                d.put("port", r.port());
                d.put("purpose", r.purpose());
                out.add(new Hit("NETWORK", r.id(), r.from() + " → " + r.to() + ":" + r.port(), evidence("NETWORK", r.id()), d));
            }
        }
        return out;
    }

    private static boolean match(String id, String q, String... fields) {
        if (id != null && !id.isBlank()) {
            return id.equalsIgnoreCase(fields[0]);
        }
        if (q == null || q.isEmpty()) {
            return true;
        }
        StringBuilder sb = new StringBuilder();
        for (String f : fields) {
            if (f != null) {
                sb.append(f.toLowerCase(Locale.ROOT)).append(' ');
            }
        }
        String hay = sb.toString();
        for (String w : q.split("\\s+")) {
            if (w.length() >= 2 && hay.contains(w)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ 근거 줄

    /** "경로:줄" (infra 루트 기준) 이 실제로 있는지. 문제가 없으면 null. */
    public String evidenceError(String ev) {
        if (root == null) {
            return "인프라 구성 목록이 없습니다 (project.yaml 의 infra)";
        }
        int c = ev.lastIndexOf(':');
        if (c <= 0) {
            return "근거 형식은 '경로:줄번호' 입니다 (sample-infra 기준): " + ev;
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
        Path f = root.resolve(path);
        if (!Files.isRegularFile(f)) {
            return "근거 파일이 없습니다 (sample-infra 기준 경로): " + path;
        }
        int n = lineCounts.computeIfAbsent(path, k -> Files2.lines(f).size());
        if (line < 1 || line > n) {
            return "줄 번호 범위 오류: " + path + " 는 " + n + "줄인데 " + line + "줄을 근거로 들었습니다";
        }
        return null;
    }

    public Path file(String rel) {
        if (root == null || rel == null || rel.contains("..")) {
            throw new IllegalArgumentException("읽을 수 없는 경로: " + rel);
        }
        Path f = root.resolve(rel).normalize();
        if (!f.startsWith(root) || !Files.isRegularFile(f)) {
            throw new IllegalArgumentException("sample-infra 에 없는 파일: " + rel);
        }
        return f;
    }

    /** 서버에서 이번에 바뀌는 구성요소 (서버 설치 목록 ∩ 대상). */
    public Set<String> changedOn(Server s, Set<String> targets) {
        Set<String> out = new LinkedHashSet<>();
        for (String c : s.components()) {
            if (targets.contains(c)) {
                out.add(c);
            }
        }
        return out;
    }

    public String summary() {
        return "서버 " + servers.size() + " · 구성요소 " + components.size() + " · 방화벽 정책 " + network.size();
    }
}
