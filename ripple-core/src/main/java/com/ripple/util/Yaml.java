package com.ripple.util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** SnakeYAML 헬퍼 — Map/List 트리로 읽는다. */
public final class Yaml {
    private Yaml() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> read(Path p) {
        try {
            Object o = new org.yaml.snakeyaml.Yaml().load(Files.readString(p, StandardCharsets.UTF_8));
            return o == null ? Collections.emptyMap() : (Map<String, Object>) o;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object m, String key) {
        Object v = m instanceof Map ? ((Map<String, Object>) m).get(key) : null;
        return v instanceof Map ? (Map<String, Object>) v : Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    public static List<Object> list(Object m, String key) {
        Object v = m instanceof Map ? ((Map<String, Object>) m).get(key) : null;
        return v instanceof List ? (List<Object>) v : Collections.emptyList();
    }

    @SuppressWarnings("unchecked")
    public static String str(Object m, String key) {
        Object v = m instanceof Map ? ((Map<String, Object>) m).get(key) : null;
        return v == null ? null : String.valueOf(v);
    }

    @SuppressWarnings("unchecked")
    public static double num(Object m, String key, double def) {
        Object v = m instanceof Map ? ((Map<String, Object>) m).get(key) : null;
        return v instanceof Number ? ((Number) v).doubleValue() : def;
    }

    /** [min, max] 쌍. */
    public static double[] range(Object m, String key) {
        List<Object> l = list(m, key);
        if (l.size() != 2) {
            throw new IllegalStateException("범위 값은 [최소, 최대] 형식이어야 합니다: " + key);
        }
        return new double[]{((Number) l.get(0)).doubleValue(), ((Number) l.get(1)).doubleValue()};
    }

    public static List<String> strings(Object m, String key) {
        List<String> out = new ArrayList<>();
        for (Object o : list(m, key)) {
            out.add(String.valueOf(o));
        }
        return out;
    }
}
