package com.ripple.log;

import com.fasterxml.jackson.databind.JsonNode;
import com.ripple.engine.Session;
import com.ripple.util.Files2;
import com.ripple.util.Json;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 분석 저널 work/journal/{session}.md — 세션당 1건. 핵심 발견(diamonds) 섹션은 필수:
 * 게이트 거부·제외 사유·정합성 경고·확인 사항을 피드백 원천으로 남긴다.
 */
public final class Journal {
    private final Path dir;

    public Journal(Path workDir) {
        this.dir = workDir.resolve("journal");
    }

    public Path write(Session s, String ts) {
        List<String> diamonds = new ArrayList<>();
        s.rejectionLog.forEach(r -> diamonds.add("게이트 거부: " + r));
        for (JsonNode ex : s.trace.path("excluded")) {
            diamonds.add("필수 후보 제외: " + Json.text(ex, "target") + " — " + Json.text(ex, "reason"));
        }
        for (JsonNode w : s.coherence.path("warnings")) {
            diamonds.add("정합성 경고 " + w.path("code").asText() + ": " + w.path("message").asText());
        }
        Json.strings(s.intent, "questions").forEach(q -> diamonds.add("확인 필요: " + q));
        if (diamonds.isEmpty()) {
            diamonds.add("특이 사항 없음 — 게이트 1회 통과, 모순 없음");
        }
        StringBuilder md = new StringBuilder();
        md.append("# 분석 저널 — ").append(s.id).append("\n\n");
        md.append("- 기록: ").append(ts).append("\n- CR: ").append(s.crId).append(" ").append(Json.text(s.cr, "title")).append('\n');
        md.append("- 모드: ").append(s.mode).append(" / 스펙 지문: ").append(s.specHash).append('\n');
        md.append("- 결과: 범위 ").append(Json.text(s.scope, "decision")).append(", 위험도 ").append(s.risk.path("level").asText())
                .append(", 참고 소요 ").append(s.effort.path("min").asDouble()).append("~").append(s.effort.path("max").asDouble())
                .append(" MD\n\n");
        md.append("## diamonds (핵심 발견)\n\n");
        diamonds.forEach(d -> md.append("- ").append(d).append('\n'));
        md.append("\n## 다음에 반영할 것\n\n");
        md.append("- 거부 사유가 반복되면 프롬프트가 아니라 게이트·규칙으로 옮긴다 (encode lessons in structure)\n");
        Path f = dir.resolve(s.id + ".md");
        Files2.write(f, md.toString());
        return f;
    }
}
