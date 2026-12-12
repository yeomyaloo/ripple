# 스킬셋

리플은 스킬 세 개를 함께 낸다. 분석을 하는 스킬, 분석으로 **산출물을 만드는** 스킬, 리플 화면을 검증하는 데 쓰는 스킬이다.

| 스킬 | 위치 | 출처 | 하는 일 |
|---|---|---|---|
| **ripple-deliverables** | [`skills/ripple-deliverables/SKILL.md`](../skills/ripple-deliverables/SKILL.md) | 손으로 씀 | "요구사항 정의서 만들어줘", "단위 테스트 해줘", "이 양식에 채워줘" 같은 요청을 받아 리플 명령으로 끝까지 잇는다. 산출물마다 무엇이 더 필요한지(설계 내용, 떠 있는 앱)와 절차가 적혀 있다. 단위·통합 테스트는 `test-kit` 으로 도구를 받고 → 화면을 읽어 테스트케이스를 적고 → Playwright 로 돌리고 → `fill --run` 으로 결과서 양식에 채운다. 설명: [산출물 만들기](deliverables.md) |
| **ripple-cr-analysis** | [`skills/ripple-cr-analysis/SKILL.md`](../skills/ripple-cr-analysis/SKILL.md) | 리플이 생성 (`export-skill`) | Claude(데스크톱·Code)가 리플 MCP 서버로 CR 영향도 분석을 하도록 안내. 10단계 순서·게이트·도구 사용법이 `ripple-spec/` 에서 자동으로 만들어져 스펙과 어긋나지 않는다 |
| **webapp-testing** | [`skills/webapp-testing/`](../skills/webapp-testing/SKILL.md) | [Anthropic 공개 스킬](https://github.com/anthropics/skills/tree/main/skills/webapp-testing) (Apache-2.0, 원본 그대로) | Playwright 로 로컬 웹앱 화면 테스트·스크린샷. 리플은 이 스킬의 `with_server.py` 로 대시보드를 띄우고 [`ripple-web/ui-test/`](../ripple-web/ui-test/) 시나리오를 돌린다 |

## ripple-cr-analysis — 스펙에서 자동 생성

```bash
java -jar ripple-core/target/ripple.jar export-skill   # ripple-spec/ → skills/ripple-cr-analysis/SKILL.md
```

- 손으로 고치지 않는다. 지시문·게이트·도구가 바뀌면 `ripple-spec/` 를 고치고 다시 생성한다.
- 파일 머리에 스펙 지문(specHash)이 찍혀 있어 어느 스펙으로 만든 스킬인지 확인할 수 있다.
- `verify` 가 스킬과 스펙이 일치하는지 검사한다.

## webapp-testing — 화면 테스트

Claude Code 에서 바로 쓰려면 `skills/webapp-testing/` 을 `.claude/skills/` 로 복사한다 (예: "대시보드 CR 목록 화면 테스트해 줘").
사람이 직접 돌릴 때는:

```bash
pip install playwright && python -m playwright install chromium   # 처음 한 번
python ripple-web/ui-test/run_ui_test.py                          # Windows: scripts\ui-test.bat
```

결과: [화면 테스트 결과 보고서](ui-test/ui-test-report.md) · [스크린샷 모음](screenshots/)
