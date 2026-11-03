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

    /** 검색 색인용 본문 — 원본 위치 표시 줄(<!-- 위치: … -->)과 원본 안내 줄(> 원본:)은 뺀다. */
    public String indexBody() {
        StringBuilder sb = new StringBuilder();
        for (int i = Math.min(bodyStartLine - 1, lines.size()); i < lines.size(); i++) {
            if (!isMeta(lines.get(i))) {
                sb.append(lines.get(i)).append('\n');
            }
        }
        return sb.toString();
    }

    /** 근거로 쓰지 않는 줄 (위치 표시·원본 안내). */
    public static boolean isMeta(String line) {
        String t = line.strip();
        return t.startsWith("<!--") || t.startsWith("> 원본:");
    }

    /** 파일에서 수집한 문서인가 (원본 파일 이름이 있음). */
    public String source() {
        return Yaml.str(meta, "source");
    }

    /**
     * 줄 번호(1부터) → 원본 위치 ("계약서.pdf 3쪽", "CR대장.xlsx 시트 'CR 대장' 12행", "절차.pptx 슬라이드 2").
     * 수집한 문서가 아니면 null.
     */
    public String sourceAt(int line) {
        String src = source();
        if (src == null || src.isBlank()) {
            return null;
        }
        String loc = null;
        for (int i = Math.min(line, lines.size()) - 1; i >= bodyStartLine - 1 && i >= 0; i--) {
            String t = lines.get(i).strip();
            if (t.startsWith("<!-- 위치: ") && t.endsWith("-->")) {
                loc = t.substring("<!-- 위치: ".length(), t.length() - 3).strip();
                break;
            }
        }
        StringBuilder sb = new StringBuilder(src);
        if (loc != null && !loc.isEmpty()) {
            sb.append(' ').append(loc.matches("p\\.\\d+") ? loc.substring(2) + "쪽" : loc);
        }
        if (line >= 1 && line <= lines.size()) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^-?\\s*\\[(\\d+)행]").matcher(lines.get(line - 1).strip());
            if (m.find()) {
                sb.append(' ').append(m.group(1)).append("행");
            }
        }
        return sb.toString();
    }
}
