package com.ripple.knowledge;

import com.ripple.util.Yaml;
import java.util.List;
import java.util.Map;

/** 지식 문서 하나 — YAML 머리말(메타데이터) + 본문. */
public final class KnowledgeDoc {
    public final String id;
    public final String type;
    public final String status;
    public final String title;
    public final String path;            // 저장소 루트 기준 상대 경로 (근거 표기용)
    public final Map<String, Object> meta;
    public final List<String> lines;      // 파일 전체 줄 (근거 줄 번호용)
    public final int bodyStartLine;       // 본문 시작 줄 (1부터)

    KnowledgeDoc(String path, Map<String, Object> meta, List<String> lines, int bodyStartLine) {
        this.path = path;
        this.meta = meta;
        this.lines = lines;
        this.bodyStartLine = bodyStartLine;
        this.id = Yaml.str(meta, "id");
        this.type = Yaml.str(meta, "type");
        this.status = Yaml.str(meta, "status");
        this.title = Yaml.str(meta, "title");
    }

    public List<String> strings(String key) {
        return Yaml.strings(meta, key);
    }

    /** 숫자 메타데이터 — 없거나 null 이면 null (지어내지 않는다). */
    public Double number(String key) {
        Object v = meta.get(key);
        return v instanceof Number n ? n.doubleValue() : null;
    }

    public String body() {
        return String.join("\n", lines.subList(Math.min(bodyStartLine - 1, lines.size()), lines.size()));
    }
}
