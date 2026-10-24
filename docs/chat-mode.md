# 채팅 모드(MCP) 사용법

API 키 없이 Claude 데스크톱 또는 Claude Code 에서 하네스를 그대로 쓴다.

1. 빌드: `cd ripple-core && mvn package`
2. 등록
   - Claude Code: 저장소 루트에서 `.mcp.json.example` 을 `.mcp.json` 으로 복사
   - Claude 데스크톱: `claude_desktop_config.json` 의 `mcpServers` 에 아래 추가 (경로는 절대 경로로)
     ```json
     "ripple": {
       "command": "java",
       "args": ["-Dfile.encoding=UTF-8", "-jar", "C:/Users/<사용자>/git/ripple/ripple-core/target/ripple.jar",
                "mcp", "--root", "C:/Users/<사용자>/git/ripple"]
     }
     ```
3. 대화: "CR-003 영향도 분석해줘"
   - `ripple_start_session` → INTENT 제출 → `ripple_impact_candidates` 로 후보 확인 → TRACE 제출 → SCOPE 제출 → IMPROVE 제출
   - 거부되면 사유가 돌아오고, 에이전트가 고쳐서 다시 제출한다 (거부 횟수는 지표로 남음)
4. 결과: `work/reports/{세션}.md`, `work/journal/`, `work/decisions.tsv`, `work/metrics.jsonl`

스킬(`skills/ripple-cr-analysis/SKILL.md`)은 스펙에서 `export-skill` 로 생성한다. 손으로 고치지 말고 `ripple-spec/` 을 고친 뒤 `manifest --write` → `export-skill`.
