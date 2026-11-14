package com.ripple.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.spec.Spec;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** analysis.schema.json 의 부분집합(type·required·minItems·items·properties·enumRef·pattern·minLength) 검증기. */
public final class SchemaValidator {
    private final Spec spec;

    public SchemaValidator(Spec spec) {
        this.spec = spec;
    }

    public List<String> validate(String phase, JsonNode payload) {
        List<String> errors = new ArrayList<>();
        JsonNode schema = spec.schema.path("phases").path(phase);
        if (schema.isMissingNode()) {
            errors.add("스키마 없음: " + phase);
            return errors;
        }
        if (payload == null || payload.isNull()) {
            errors.add("[SCHEMA] payload 가 비어 있습니다");
            return errors;
        }
        check(schema, payload, phase, errors);
        return errors;
    }

    private void check(JsonNode schema, JsonNode v, String path, List<String> errors) {
        JsonNode type = schema.get("type");
        if (type != null && !typeOk(type, v)) {
            errors.add("[SCHEMA] " + path + " 의 형식은 " + type + " 이어야 합니다");
            return;
        }
        if (v == null || v.isNull()) {
            return;
        }
        if (v.isObject()) {
            for (JsonNode req : schema.path("required")) {
                JsonNode f = v.get(req.asText());
                // null 을 허용하는 항목(type 에 "null" 포함)은 값이 null 이어도 '적은 것'으로 본다 — 예: 해당 없음을 명시
                boolean nullAllowed = schema.path("properties").path(req.asText()).path("type").toString().contains("\"null\"");
                if (f == null || f.isNull() && !nullAllowed) {
                    errors.add("[SCHEMA] " + path + "." + req.asText() + " 필수 항목이 없습니다");
                }
            }
            Iterator<Map.Entry<String, JsonNode>> it = schema.path("properties").fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode f = v.get(e.getKey());
                if (f != null) {
                    check(e.getValue(), f, path + "." + e.getKey(), errors);
                }
            }
        }
        if (v.isArray()) {
            int min = schema.path("minItems").asInt(0);
            if (v.size() < min) {
                errors.add("[SCHEMA] " + path + " 는 최소 " + min + "개가 필요합니다");
            }
            JsonNode items = schema.get("items");
            if (items != null) {
                for (int i = 0; i < v.size(); i++) {
                    check(items, v.get(i), path + "[" + i + "]", errors);
                }
            }
        }
        if (v.isTextual()) {
            String s = v.asText();
            if (schema.has("minLength") && s.length() < schema.get("minLength").asInt()) {
                errors.add("[SCHEMA] " + path + " 가 너무 짧습니다");
            }
            if (schema.has("pattern") && !Pattern.compile(schema.get("pattern").asText()).matcher(s).find()) {
                errors.add("[SCHEMA] " + path + " 형식 오류: \"" + s + "\" (패턴 " + schema.get("pattern").asText() + ")");
            }
            if (schema.has("enumRef")) {
                List<String> allowed = allowed(schema.get("enumRef").asText());
                if (!allowed.contains(s)) {
                    errors.add("[SCHEMA] " + path + " 허용 코드값이 아닙니다: \"" + s + "\" — 허용: " + allowed);
                }
            }
        }
    }

    private List<String> allowed(String ref) {
        return switch (ref) {
            case "taxonomy.changeTypes" -> spec.changeTypes();
            case "taxonomy.impactKinds" -> spec.impactKinds();
            case "taxonomy.scopeDecisions" -> spec.scopeDecisions();
            case "taxonomy.environments" -> com.ripple.util.Yaml.strings(spec.taxonomy, "environments");
            case "taxonomy.severities" -> new java.util.ArrayList<>(com.ripple.util.Yaml.map(spec.taxonomy, "severities").keySet());
            default -> List.of();
        };
    }

    private static boolean typeOk(JsonNode type, JsonNode v) {
        if (type.isArray()) {
            for (JsonNode t : type) {
                if (one(t.asText(), v)) {
                    return true;
                }
            }
            return false;
        }
        return one(type.asText(), v);
    }

    private static boolean one(String t, JsonNode v) {
        boolean isNull = v == null || v.isNull();
        return switch (t) {
            case "null" -> isNull;
            case "object" -> !isNull && v.isObject();
            case "array" -> !isNull && v.isArray();
            case "string" -> !isNull && v.isTextual();
            case "boolean" -> !isNull && v.isBoolean();
            case "integer", "number" -> !isNull && v.isNumber();
            default -> true;
        };
    }
}
