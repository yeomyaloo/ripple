package com.ripple.deliverable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.engine.Session;
import com.ripple.spec.Spec;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 설계 내용 보관 — work/design/{분석 번호}.json. 분석설계서의 '무엇을 어떻게 바꿀지'를 채운다.
 *
 * 설계는 리플이 쓰지 않는다. 사람이나 코딩 에이전트가 써서 올리고, 리플은 검사만 한다 (분석 단계의 자동 검사와 같은 생각):
 *  - 영향 추적에 없는 대상의 설계는 거부 — 분석 범위 밖을 슬쩍 고치는 설계를 막는다
 *  - 바꿀 내용(toBe)이 빈 설계는 거부
 *  - 근거로 든 파일:줄이 실제로 없으면 거부
 *  - 하나라도 걸리면 전부 받지 않고 이유를 돌려준다
 * 설계 내용이 맞는지(로직이 옳은지)는 검사하지 못한다. 그건 검토하는 사람이 본다.
 *
 * 올리는 파일: {"by": "작성자", "items": [{"target": "영향 추적의 대상", "asIs": "지금 동작", "toBe": "바꿀 내용", "refs": ["경로:줄", ...]}]}
 */
public final class DesignStore {
    /** 올리기 결과 — errors 가 비어 있어야 받은 것 */
    public record Result(List<String> errors, int accepted, int total) {
        public boolean ok() {
            return errors.isEmpty();
        }
    }

    private static final Pattern REF = Pattern.compile("^(.+):(\\d+)$");
    private static final Set<String> INFRA_KINDS = Set.of("SERVER", "COMPONENT", "NETWORK");

    private final Path root;
    /** 작업 폴더 — 산출물이 같은 폴더의 시험 기록을 읽을 때 쓴다 */
    final Path workDir;

    public DesignStore(Path workDir) {
        this.root = workDir.resolve("design");
        this.workDir = workDir;
    }

    private Path file(String sessionId) {
        return root.resolve(sessionId.replaceAll("[^A-Za-z0-9._-]", "_") + ".json");
    }

    /** 올려 둔 설계: 대상 → {target, asIs, toBe, refs, by, at}. 없으면 빈 맵. */
    public Map<String, JsonNode> load(String sessionId) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        if (!sessionId.isBlank() && Files.exists(file(sessionId))) {
            Json.read(file(sessionId)).path("items").forEach(x -> out.put(x.path("target").asText(), x));
        }
        return out;
    }

    /** 화면용 — 변경 대상마다 분석 내용과 올려 둔 설계를 나란히. 설계가 없는 대상은 design 이 없다. */
    public ObjectNode view(Session s) {
        Map<String, JsonNode> have = load(s.id);
        ObjectNode o = Json.obj();
        ArrayNode items = o.putArray("items");
        int done = 0;
        for (JsonNode im : s.trace.path("impacts")) {
            ObjectNode x = items.addObject();
            String target = im.path("target").asText();
            x.put("kind", im.path("kind").asText());
            x.put("target", target);
            x.put("change", im.path("change").asText(""));
            x.put("evidence", im.path("evidence").asText(""));
            x.put("newItem", im.path("newItem").asBoolean(false));
            if (have.containsKey(target)) {
                x.set("design", have.get(target));
                done++;
            }
        }
        o.put("total", items.size());
        o.put("done", done);
        return o;
    }

    /** 화면에서 받은 설계(JSON 글)를 올린다 — 파일로 올리는 것과 같은 검사를 거친다. */
    public Result importText(Session s, String json, Spec spec, String ts) {
        try {
            Path tmp = Files.createTempFile("ripple-design", ".json");
            try {
                Files.writeString(tmp, json, StandardCharsets.UTF_8);
                return importFrom(s, tmp, spec, ts);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** 설계 파일을 올린다. 같은 대상을 다시 올리면 새 것으로 바꾼다. */
    public Result importFrom(Session s, Path from, Spec spec, String ts) {
        List<String> errors = new ArrayList<>();
        JsonNode doc;
        try {
            String text = Files.readString(from, StandardCharsets.UTF_8);
            doc = Json.parse(text.startsWith("﻿") ? text.substring(1) : text);
        } catch (IOException | RuntimeException e) {
            return new Result(List.of("설계 파일을 읽지 못했습니다: " + e.getMessage()), 0, s.trace.path("impacts").size());
        }
        JsonNode items = doc.path("items");
        if (!items.isArray() || items.isEmpty()) {
            return new Result(List.of("설계가 없습니다 — {\"by\": \"작성자\", \"items\": [{\"target\", \"toBe\", ...}]} 형식이어야 합니다"), 0,
                    s.trace.path("impacts").size());
        }
        Map<String, String> kindOf = new LinkedHashMap<>();
        s.trace.path("impacts").forEach(im -> kindOf.put(im.path("target").asText(), im.path("kind").asText()));
        String by = doc.path("by").asText("");
        Map<String, ObjectNode> accepted = new LinkedHashMap<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode it : items) {
            String target = it.path("target").asText("");
            String label = target.isBlank() ? "(대상 없음)" : target;
            if (!kindOf.containsKey(target)) {
                errors.add("[대상 확인] " + label + " — 영향 추적에 없는 대상입니다. 분석 범위 밖을 고치려면 분석을 다시 하세요");
                continue;
            }
            if (!seen.add(target)) {
                errors.add("[대상 확인] " + label + " — 같은 대상의 설계가 두 번 있습니다");
                continue;
            }
            if (it.path("toBe").asText("").isBlank()) {
                errors.add("[설계 내용] " + label + " — 바꿀 내용(toBe)이 비어 있습니다");
                continue;
            }
            boolean bad = false;
            ArrayNode refs = Json.arr();
            for (JsonNode r : it.path("refs")) {
                String why = checkRef(spec, kindOf.get(target), r.asText(""));
                if (why != null) {
                    errors.add("[근거 확인] " + label + " — " + why);
                    bad = true;
                } else {
                    refs.add(r.asText());
                }
            }
            if (bad) {
                continue;
            }
            ObjectNode o = Json.obj();
            o.put("target", target);
            o.put("asIs", it.path("asIs").asText(""));
            o.put("toBe", it.path("toBe").asText());
            o.set("refs", refs);
            o.put("by", it.path("by").asText(by));
            o.put("at", ts);
            accepted.put(target, o);
        }
        if (!errors.isEmpty()) {
            return new Result(errors, 0, kindOf.size());
        }
        // 읽고-합치고-쓰기를 한 번에 하나씩 — 화면과 채팅이 동시에 올려도 한쪽 것이 사라지지 않는다
        com.ripple.util.Files2.withLock(file(s.id), () -> {
            Map<String, JsonNode> merged = load(s.id);
            merged.putAll(accepted);
            ObjectNode out = Json.obj();
            out.put("sessionId", s.id);
            ArrayNode arr = out.putArray("items");
            merged.values().forEach(arr::add);
            Json.write(file(s.id), out);
            return null;
        });
        return new Result(errors, accepted.size(), kindOf.size());
    }

    /** 근거 '경로:줄' 이 실제로 있는가. 없으면 이유, 있으면 null. */
    static String checkRef(Spec spec, String kind, String ref) {
        Matcher m = REF.matcher(ref.strip());
        if (!m.matches()) {
            return "근거는 '경로:줄' 형식이어야 합니다: \"" + ref + "\"";
        }
        List<String> lines = readLines(spec, kind, m.group(1));
        if (lines == null) {
            return "근거 파일이 없습니다: " + m.group(1);
        }
        int line = Integer.parseInt(m.group(2));
        if (line < 1 || line > lines.size()) {
            return "근거 줄이 파일에 없습니다: " + ref + " (파일은 " + lines.size() + "줄)";
        }
        return null;
    }

    /** 분석 대상 파일 읽기 — 앱은 소스 폴더 기준, 인프라는 운영 환경 폴더 기준. 폴더 밖이거나 없으면 null. */
    static List<String> readLines(Spec spec, String kind, String rel) {
        List<Path> bases = new ArrayList<>();
        Path source = spec.root.resolve(String.valueOf(Yaml.str(spec.project, "sourceRoot")));
        String infraRoot = Yaml.str(Yaml.map(spec.project, "infra"), "root");
        Path infra = infraRoot == null ? null : spec.root.resolve(infraRoot);
        if (INFRA_KINDS.contains(kind) && infra != null) {
            bases.add(infra);
            bases.add(source);
        } else {
            bases.add(source);
            if (infra != null) {
                bases.add(infra);
            }
        }
        for (Path base : bases) {
            Path b = base.toAbsolutePath().normalize();
            Path p = b.resolve(rel.strip()).normalize();
            if (p.startsWith(b) && Files.isRegularFile(p)) {
                try {
                    return Files.readAllLines(p, StandardCharsets.UTF_8);
                } catch (IOException | RuntimeException e) {
                    return null;
                }
            }
        }
        return null;
    }

    /** 근거 줄 주변을 소스에서 그대로 읽어 온다 (앞 2줄 ~ 뒤 6줄). 근거 줄은 ▶ 로 표시. 못 읽으면 빈 글. */
    public static String excerpt(Spec spec, String kind, String evidence) {
        if (evidence == null) {
            return "";
        }
        Matcher m = REF.matcher(evidence.strip());
        if (!m.matches()) {
            return "";
        }
        List<String> lines = readLines(spec, kind, m.group(1));
        int line = Integer.parseInt(m.group(2));
        if (lines == null || line < 1 || line > lines.size()) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (int i = Math.max(1, line - 2); i <= Math.min(lines.size(), line + 6); i++) {
            String text = lines.get(i - 1).replace("\t", "    ");
            if (text.length() > 160) {
                text = text.substring(0, 160) + " …";
            }
            b.append(i == line ? "▶ " : "  ").append(String.format("%4d", i)).append("  ").append(text).append('\n');
        }
        return b.toString().stripTrailing();
    }
}
