package com.ripple.spec;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import com.ripple.util.Yaml;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 단일 정의 원본(ripple-spec/) 로더. 채팅·API·CLI 모드가 모두 이 객체 하나를 쓴다.
 * manifest.yaml 의 파일 지문(sha256)과 실제 파일을 비교해 스펙 지문(specHash)을 만든다.
 */
public final class Spec {
    public static final String PROTOCOL_VERSION = "1.0";
    public static final List<String> SUPPORTED_PROTOCOLS = List.of("1.0");

    public final Path root;
    public final Path specDir;
    public final Map<String, Object> manifest;
    public final Map<String, Object> workflow;
    public final Map<String, Object> tools;
    public final Map<String, Object> taxonomy;
    public final Map<String, Object> crTemplate;
    public final Map<String, Object> project;
    public final Map<String, Object> api;
    public final Map<String, Object> riskRules;
    public final Map<String, Object> effortReference;
    public final Map<String, Object> rateCard;
    public final Map<String, Object> scheduleRules;
    public final Map<String, Object> knowledgeSchema;
    public final JsonNode schema;
    public final Map<String, String> prompts = new LinkedHashMap<>();
    public final String specHash;
    /** 개인정보 가리기 — AI 에게 넘기는 도구 결과에 적용 (project.yaml 의 privacy) */
    public final com.ripple.util.Masker masker;

    public Spec(Path root) {
        this.root = root.toAbsolutePath().normalize();
        this.specDir = this.root.resolve("ripple-spec");
        if (!Files.isDirectory(specDir)) {
            throw new IllegalArgumentException("ripple-spec 폴더를 찾을 수 없습니다: " + specDir
                    + " (--root 로 저장소 루트를 지정하세요)");
        }
        Path manifestFile = specDir.resolve("manifest.yaml");
        this.manifest = Files.exists(manifestFile) ? Yaml.read(manifestFile) : Map.of();
        String pv = Yaml.str(manifest, "protocolVersion");
        if (pv != null && !SUPPORTED_PROTOCOLS.contains(pv)) {
            throw new IllegalStateException("지원하지 않는 프로토콜 버전입니다: " + pv + " (지원: " + SUPPORTED_PROTOCOLS + ")");
        }
        this.workflow = Yaml.read(specDir.resolve("workflow.yaml"));
        this.tools = Yaml.read(specDir.resolve("tools.yaml"));
        this.taxonomy = Yaml.read(specDir.resolve("taxonomy.yaml"));
        this.crTemplate = Yaml.read(specDir.resolve("cr-template.yaml"));
        this.project = Yaml.read(specDir.resolve("project.yaml"));
        this.api = Yaml.read(specDir.resolve("api.yaml"));
        this.riskRules = Yaml.read(specDir.resolve("rules/risk-rules.yaml"));
        this.effortReference = Yaml.read(specDir.resolve("rules/effort-reference.yaml"));
        this.rateCard = Yaml.read(specDir.resolve("rules/rate-card.yaml"));
        Path sr = specDir.resolve("rules/schedule-rules.yaml");
        this.scheduleRules = Files.exists(sr) ? Yaml.read(sr) : Map.of();
        Path ks = specDir.resolve("knowledge-schema.yaml");
        this.knowledgeSchema = Files.exists(ks) ? Yaml.read(ks) : Map.of();
        this.schema = Json.read(specDir.resolve("schemas/analysis.schema.json"));
        try (Stream<Path> s = Files.list(specDir.resolve("prompts"))) {
            s.sorted().forEach(p -> prompts.put(p.getFileName().toString().replace(".md", ""), Files2.read(p)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.specHash = computeHash(fileHashes(specDir));
        this.masker = com.ripple.util.Masker.of(project);
    }

    /** 매니페스트에 넣을 스펙 파일 목록 (manifest.yaml 자신 제외), 정렬된 상대 경로 → sha256. */
    public static Map<String, String> fileHashes(Path specDir) {
        Map<String, String> out = new LinkedHashMap<>();
        try (Stream<Path> s = Files.walk(specDir)) {
            s.filter(Files::isRegularFile)
                    .filter(p -> !p.getFileName().toString().equals("manifest.yaml"))
                    .map(p -> Files2.slash(specDir.relativize(p)))
                    .sorted()
                    .forEach(rel -> out.put(rel, Files2.sha256Normalized(specDir.resolve(rel))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    public static String computeHash(Map<String, String> files) {
        StringBuilder sb = new StringBuilder();
        files.forEach((k, v) -> sb.append(k).append('=').append(v).append('\n'));
        return Files2.sha256(sb.toString()).substring(0, 16);
    }

    /** 매니페스트와 실제 파일 비교 — 불일치 목록 (비어 있으면 정상). */
    public List<String> verifyManifest() {
        List<String> errors = new ArrayList<>();
        if (manifest.isEmpty()) {
            errors.add("manifest.yaml 없음 — `ripple manifest --write` 로 생성하세요");
            return errors;
        }
        Map<String, String> actual = fileHashes(specDir);
        Map<String, String> declared = new LinkedHashMap<>();
        for (Object o : Yaml.list(manifest, "files")) {
            declared.put(Yaml.str(o, "path"), Yaml.str(o, "sha256"));
        }
        for (Map.Entry<String, String> e : actual.entrySet()) {
            String d = declared.get(e.getKey());
            if (d == null) {
                errors.add("매니페스트에 없는 스펙 파일: " + e.getKey());
            } else if (!d.equals(e.getValue())) {
                errors.add("스펙 파일 지문 불일치: " + e.getKey());
            }
        }
        for (String k : declared.keySet()) {
            if (!actual.containsKey(k)) {
                errors.add("매니페스트의 파일이 없음: " + k);
            }
        }
        String declaredHash = Yaml.str(manifest, "specHash");
        if (declaredHash != null && !declaredHash.equals(specHash)) {
            errors.add("specHash 불일치: 매니페스트=" + declaredHash + " 실제=" + specHash);
        }
        return errors;
    }

    /** manifest.yaml 내용 생성. */
    public static String renderManifest(Path specDir) {
        Map<String, String> files = fileHashes(specDir);
        StringBuilder sb = new StringBuilder();
        sb.append("# Ripple 스펙 매니페스트 — 자동 생성(`ripple manifest --write`). 손으로 고치지 마세요.\n");
        sb.append("# 모든 모드(채팅·API·CLI)는 이 지문(specHash)을 세션·지표에 기록해 같은 스펙으로 동작했음을 증명한다.\n");
        sb.append("protocolVersion: \"").append(PROTOCOL_VERSION).append("\"\n");
        sb.append("supportedProtocols: [\"1.0\"]\n");
        sb.append("name: ripple-spec\n");
        sb.append("specHash: \"").append(computeHash(files)).append("\"\n");
        sb.append("files:\n");
        files.forEach((k, v) -> sb.append("  - path: ").append(k).append("\n    sha256: ").append(v).append('\n'));
        return sb.toString();
    }

    // ------------------------------------------------------------------ 편의 조회

    public List<Map<String, Object>> phases() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Yaml.list(workflow, "phases")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) o;
            out.add(m);
        }
        return out;
    }

    public List<String> phaseIds() {
        List<String> ids = new ArrayList<>();
        phases().forEach(p -> ids.add(String.valueOf(p.get("id"))));
        return ids;
    }

    public Map<String, Object> phase(String id) {
        return phases().stream().filter(p -> id.equals(p.get("id"))).findFirst().orElse(null);
    }

    public boolean isAgentPhase(String id) {
        Map<String, Object> p = phase(id);
        return p != null && "AGENT".equals(p.get("actor"));
    }

    public List<String> gates(String phaseId) {
        return Yaml.strings(phase(phaseId), "gates");
    }

    public String promptFor(String phaseId) {
        Map<String, Object> p = phase(phaseId);
        String path = p == null ? null : Yaml.str(p, "prompt");
        if (path == null) {
            return null;
        }
        return prompts.get(path.replace("prompts/", "").replace(".md", ""));
    }

    public List<String> changeTypes() {
        return new ArrayList<>(Yaml.map(taxonomy, "changeTypes").keySet());
    }

    public List<String> scopeDecisions() {
        return new ArrayList<>(Yaml.map(taxonomy, "scopeDecisions").keySet());
    }

    public List<String> impactKinds() {
        return Yaml.strings(taxonomy, "impactKinds");
    }

    /** 인프라 영향 종류 (SERVER·COMPONENT·NETWORK). */
    public List<String> infraKinds() {
        return Yaml.strings(taxonomy, "infraKinds");
    }

    public Map<String, Object> terms() {
        return Yaml.map(taxonomy, "terms");
    }

    public Path sourceRoot() {
        return root.resolve(Yaml.str(project, "sourceRoot"));
    }

    public String projectPath(String key) {
        return Yaml.str(project, key);
    }

    public Path artifact(String key) {
        return root.resolve(Yaml.str(Yaml.map(project, "artifacts"), key));
    }

    /** 지식 문서 폴더 (project.yaml 의 knowledge). 없으면 null. */
    public Path knowledgeRoot() {
        String k = Yaml.str(project, "knowledge");
        return k == null ? null : root.resolve(k);
    }

    public Path crPath(String key) {
        return root.resolve(Yaml.str(Yaml.map(project, "cr"), key));
    }
}
