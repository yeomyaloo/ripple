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
3. 대화 — **그냥 말하면 됩니다** (CR 번호·양식 몰라도 됨)
   - "골드 위에 VIP 등급 하나 더 생길 건데 어디 바뀌는지 찾아줘" → 리플 MCP 서버가 Claude 에게 보내는 안내(instructions)대로 Claude 가 `ripple_start_session(request=그 문장)` 을 부르고, 하네스가 요청서 초안(CR-901~)을 만든다. 모르는 칸은 `[확인 필요]`
   - CR 번호가 있으면 "CR-003 영향도 분석해줘"
   - Claude 데스크톱 프롬프트 메뉴(＋ → 리플)의 **"리플: 변경 영향 분석"** 을 고르고 한 줄만 적어도 된다 (MCP prompts `analyze_change`)
   - 대시보드 [CR 접수·실행]에서 문장을 적으면 세션이 열리고 **Claude 에 붙여넣을 문구**를 복사 버튼으로 준다
4. 진행 — 지시문은 하네스가 **자동 조립**한다
   - 각 단계 instruction = 고정 지시문(`ripple-spec/prompts`) + 이번 CR 맥락
     - INTENT: 요청서(초안이면 빈칸), 용어집의 업무어 → 코드 용어, 허용 변경유형, 비슷한 과거 CR 의 유형
     - TRACE: 정적 분석 그래프 후보(필수 표시·근거 `파일:줄`), 과거 CR 회고
     - SCOPE: 관련 기준선 요구사항 원문(낱말 겹침 + RTM 연결), 계약 조항
     - IMPROVE: 위험도 요인·참고 소요·유사 실적, 과거 회고
     - 거부되면: 직전 거부 사유를 넣어 다시 조립
   - 조립된 지시문은 세션에 남고 대시보드 [하네스 기록] 탭 "AI 에게 준 지시문" 에서 그대로 볼 수 있다
   - 거부되면 사유가 돌아오고, 에이전트가 고쳐서 다시 제출한다 (거부 횟수는 지표로 남음)
5. 결과: `work/reports/{세션}.md`, `work/journal/`, `work/decisions.tsv`, `work/metrics.jsonl`

스킬(`skills/ripple-cr-analysis/SKILL.md`)은 스펙에서 `export-skill` 로 생성한다. 손으로 고치지 말고 `ripple-spec/` 을 고친 뒤 `manifest --write` → `export-skill`.
