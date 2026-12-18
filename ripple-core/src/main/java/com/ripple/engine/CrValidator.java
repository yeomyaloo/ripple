package com.ripple.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ripple.spec.Spec;
import com.ripple.util.Json;
import com.ripple.util.Xlsx;
import com.ripple.util.Yaml;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** CR 양식 검증·적재 (cr-template.yaml 기준). xlsx 와 json 을 같은 표준 JSON 으로 만든다. */
public final class CrValidator {
    private final Spec spec;

    public CrValidator(Spec spec) {
        this.spec = spec;
    }

    public List<String> validate(JsonNode cr) {
        List<String> errors = new ArrayList<>();
        for (Object f : Yaml.list(spec.crTemplate, "fields")) {
            String key = Yaml.str(f, "key");
            String label = Yaml.str(f, "label");
            String v = Json.text(cr, key);
            boolean required = Boolean.parseBoolean(Yaml.str(f, "required"));
            if (v == null || v.isBlank()) {
                if (required) {
                    errors.add("[CR_TEMPLATE] '" + label + "'(" + key + ") 필수 항목이 비었습니다");
                }
                continue;
            }
            String pattern = Yaml.str(f, "pattern");
            if (pattern != null && !Pattern.compile(pattern).matcher(v).find()) {
                errors.add("[CR_TEMPLATE] '" + label + "' 형식 오류: \"" + v + "\"");
            }
            List<String> en = Yaml.strings(f, "enum");
            if (!en.isEmpty() && !en.contains(v)) {
                errors.add("[CR_TEMPLATE] '" + label + "' 허용 값이 아닙니다: \"" + v + "\" — 허용: " + en);
            }
            double min = Yaml.num(f, "minLength", 0);
            if (v.length() < min) {
                errors.add("[CR_TEMPLATE] '" + label + "' 내용이 너무 짧습니다(최소 " + (int) min + "자)");
            }
            double max = Yaml.num(f, "maxLength", Double.MAX_VALUE);
            if (v.length() > max) {
                errors.add("[CR_TEMPLATE] '" + label + "' 내용이 너무 깁니다(최대 " + (int) max + "자)");
            }
        }
        return errors;
    }

    /** 형식 검사는 통과하지만 아직 모르는 칸 — 값이 '[확인 필요]' 이거나, 초안을 만들 때 비워 둔 칸(missingFields). 칸 이름 목록. */
    public List<String> unsure(JsonNode cr) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (Object f : Yaml.list(spec.crTemplate, "fields")) {
            String v = Json.text(cr, Yaml.str(f, "key"));
            if (v != null && v.contains("[확인 필요]")) {
                out.add(Yaml.str(f, "label"));
            }
        }
        for (JsonNode m : cr.path("missingFields")) {
            String name = m.asText().replaceAll("\\(.*\\)$", "").strip();
            if (out.stream().noneMatch(name::equals)) {
                out.add(name);
            }
        }
        return new ArrayList<>(out);
    }

    /** "CR-001" 또는 파일 경로(.json/.xlsx) → 표준 CR JSON. */
    public JsonNode load(String ref) {
        Path p;
        if (ref.matches("CR-\\d{3}")) {
            Path json = spec.crPath("cases").resolve(ref + ".json");
            Path xlsx = spec.crPath("cases").resolve(ref + ".xlsx");
            p = Files.exists(json) ? json : xlsx;
        } else {
            p = Path.of(ref);
            if (!p.isAbsolute()) {
                p = spec.root.resolve(ref);
            }
        }
        if (!Files.exists(p)) {
            throw new IllegalArgumentException("CR 을 찾을 수 없습니다: " + ref);
        }
        return p.toString().toLowerCase().endsWith(".xlsx") ? fromXlsx(p) : Json.read(p);
    }

    public JsonNode fromXlsx(Path p) {
        ObjectNode out = Json.obj();
        List<List<String>> rows = Xlsx.readFirstSheet(p);
        for (Object f : Yaml.list(spec.crTemplate, "fields")) {
            String key = Yaml.str(f, "key");
            String label = Yaml.str(f, "label");
            String value = "";
            for (List<String> r : rows) {
                if (label.equals(Xlsx.cell(r, 0)) || key.equals(Xlsx.cell(r, 0))) {
                    value = r.size() > 1 && r.get(1) != null ? r.get(1) : "";
                    break;
                }
            }
            out.put(key, value);
        }
        return out;
    }
}
