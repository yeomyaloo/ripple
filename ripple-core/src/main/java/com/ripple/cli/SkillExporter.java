package com.ripple.cli;

import com.ripple.spec.Spec;
import com.ripple.util.Files2;
import com.ripple.util.Yaml;
import java.nio.file.Path;
import java.util.Map;

/** 채팅 모드용 SKILL.md 를 스펙에서 생성한다 (손 편집 금지 — 스펙을 고치고 다시 생성). */
public final class SkillExporter {
    private SkillExporter() {
    }

    public static String render(Spec spec) {
        StringBuilder md = new StringBuilder();
        md.append("---\n");
        md.append("name: ripple-cr-analysis\n");
        md.append("description: 변경요청(CR) 요청서를 받아 영향 범위·계약 범위·위험도·추가 소요 근거를 담은 영향도 분석서를 만든다. "
                + "Ripple MCP 서버(ripple.jar mcp)의 하네스가 단계 순서와 검증을 강제한다.\n");
        md.append("---\n\n");
        md.append("<!-- 자동 생성: `java -jar ripple-core/target/ripple.jar export-skill` · spec ").append(spec.specHash)
                .append(" · 손으로 고치지 마세요 -->\n\n");
        md.append("# Ripple — CR 영향도 분석\n\n");
        md.append("## 준비\n\n");
        md.append("**플러그인으로 설치했으면 준비할 것이 없다.** MCP 서버(ripple)가 같이 등록되고, 열려 있는 프로젝트 폴더를 자동으로 찾는다. "
                + "도구가 `ripple_setup_help` 하나만 보이면 그 폴더가 준비되지 않은 것이다 — 불러서 나온 안내를 사용자에게 전한다.\n\n");
        md.append("플러그인 없이 직접 등록할 때 (Claude 데스크톱 `claude_desktop_config.json` 또는 Claude Code `.mcp.json`):\n\n");
        md.append("```json\n{\n  \"mcpServers\": {\n    \"ripple\": {\n      \"command\": \"java\",\n"
                + "      \"args\": [\"-Dfile.encoding=UTF-8\", \"-jar\", \"<저장소>/ripple-core/target/ripple.jar\", \"mcp\", \"--root\", \"<저장소>\"]\n"
                + "    }\n  }\n}\n```\n\n");
        md.append("## 진행 순서 (하네스가 강제)\n\n| # | 단계 | 수행 | 산출 | 게이트 |\n|---|---|---|---|---|\n");
        int i = 1;
        for (Map<String, Object> p : spec.phases()) {
            md.append("| ").append(i++).append(" | ").append(p.get("id")).append(" ").append(p.get("name")).append(" | ")
                    .append("AGENT".equals(p.get("actor")) ? "**나(에이전트)**" : "하네스").append(" | ")
                    .append(String.valueOf(p.get("output")).replace("|", "/")).append(" | ")
                    .append(String.join(", ", Yaml.strings(p, "gates"))).append(" |\n");
        }
        md.append("\n## 도구\n\n");
        for (Object t : Yaml.list(spec.tools, "tools")) {
            md.append("- `").append(Yaml.str(t, "name")).append("` — ").append(Yaml.str(t, "description")).append('\n');
        }
        md.append("\n## 지시문\n\n");
        for (String k : new String[]{"system", "intent", "trace", "scope", "improve"}) {
            String body = spec.prompts.get(k);
            if (body != null) {
                md.append(body.replaceAll("(?m)^# ", "### ")).append('\n');
            }
        }
        md.append("## 규칙 요약\n\n");
        md.append("- 위험도·추가 소요·산출물 매핑은 하네스가 규칙(`ripple-spec/rules/`)으로 계산 — 직접 계산하지 않는다\n");
        md.append("- 단가·금액은 비워 둔다. 총액은 담당자가 확정\n");
        md.append("- 근거 없는 칸은 `[확인 필요]`\n");
        return md.toString();
    }

    public static Path write(Spec spec) {
        Path out = spec.root.resolve("skills/ripple-cr-analysis/SKILL.md");
        Files2.write(out, render(spec));
        return out;
    }
}
