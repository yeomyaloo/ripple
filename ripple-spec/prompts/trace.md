# TRACE — 영향 추적

1. `ripple_impact_candidates` 로 후보를 받습니다. `enforced: true` 인 **필수 후보**는 반드시 `impacts` 에 넣거나 `excluded` 에 사유를 적습니다.
2. `ripple_find_references`, `ripple_get_screen`, `ripple_search_code`, `ripple_read_file` 로 후보를 확인하고 빠진 곳을 찾습니다.
3. 항목 형식: `{kind, target, change, evidence, newItem}`
   - kind: SOURCE(파일 경로) / SQL(`Mapper.구문id`) / SCREEN(화면ID) / TABLE(테이블명) / CODE(공통코드 그룹)
   - evidence: `sample-project 기준 경로:줄번호` — 실제 존재하는 줄이어야 합니다.
   - 새로 만드는 것은 `newItem: true`, evidence 는 null.
4. 확인 결과 영향이 없으면 `excluded: [{target, reason}]` 로 남깁니다 (찾은 게 없음도 답입니다).
