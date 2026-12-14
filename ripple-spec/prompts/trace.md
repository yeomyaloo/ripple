# TRACE — 영향 추적

1. `ripple_impact_candidates` 로 후보를 받습니다. `enforced: true` 인 **필수 후보**는 반드시 `impacts` 에 넣거나 `excluded` 에 사유를 적습니다.
2. `ripple_find_references`, `ripple_get_screen`, `ripple_search_code`, `ripple_read_file` 로 후보를 확인하고 빠진 곳을 찾습니다.
3. 항목 형식: `{kind, target, change, evidence, newItem}`
   - kind: SOURCE(파일 경로) / SQL(`Mapper.구문id`) / SCREEN(화면ID) / TABLE(테이블명) / CODE(공통코드 그룹)
   - target: 후보를 그대로 쓸 때는 후보의 `target` 값을 씁니다 (`key` 의 `sources:`·`screens:` 머리말은 붙이지 않습니다).
   - evidence: `소스 폴더 기준 경로:줄번호` — 실제 존재하는 줄이어야 합니다. 후보의 `evidence` 를 그대로 써도 됩니다.
   - 새로 만드는 것은 `newItem: true`, evidence 는 null.
   - 화면 번호가 있는 화면은 SCREEN 하나로 적습니다. 같은 화면의 템플릿 파일을 SOURCE 로 또 적지 않습니다 (공수가 두 번 잡힙니다). 화면 번호가 없는 템플릿(조각 화면 등)은 SOURCE 로 적습니다.
   - 값·기대 결과가 바뀌어 고쳐야 하는 기존 테스트 코드도 SOURCE 로 적습니다.
4. 확인 결과 영향이 없으면 `excluded: [{target, reason}]` 로 남깁니다 (찾은 게 없음도 답입니다). 사유는 확인한 사실로 적습니다 — 아직 정해지지 않아 모르는 것은 사유로 쓰지 않습니다. 추적하다 새로 생긴 확인 사항은 IMPROVE 단계의 개선 제안에 `[확인 필요]` 로 적습니다.
   코드는 고치지 않지만 동작이 바뀌는 곳(예: 이미 `@Valid` 로 받는 컨트롤러)은 제외 사유에 '수정 없음, 동작은 바뀜'이라고 적습니다.
5. `ripple_search_code` 는 소스 폴더 전체(빌드 파일 포함)에서 찾고 50건에서 끊습니다. 결과에 `truncated: true` 가 있으면 더 구체적인 낱말로 다시 찾습니다.

인프라 영향 (운영 환경 `sample-infra`)
- kind: SERVER(서버 ID, 예 PRD-WAS-01) / COMPONENT(구성요소 ID, 예 TOMCAT_EMBED) / NETWORK(방화벽 정책 ID, 예 FW-005)
- evidence: **sample-infra 기준** `경로:줄` — `ripple_get_infra` 결과의 evidence 나 `ripple_read_infra_file` 로 확인한 설정 줄
- 작업할 서버는 환경별로 모두 적습니다(운영·검증·개발). 이중화·중단 시간·일정은 하네스가 계산합니다.
- 새 서버·새 정책은 `newItem: true`, evidence 는 null.
- 앱과 묶인 구성요소(JDK·내장 Tomcat·JDBC·DB)는 앱 쪽 수정 위치(예: `pom.xml`)도 SOURCE 로 함께 적습니다.
