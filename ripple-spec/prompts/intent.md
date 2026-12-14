# INTENT — 의도 해석

CR 요청서(일상어)를 읽고 무엇을 바꾸려는지 정리합니다.

제출 형식
- `changeTypes`: taxonomy 의 허용 코드값만 (예: CODE_VALUE_ADD, POLICY_VALUE_CHANGE, FIELD_ADD, SCREEN_CHANGE, QUERY_CHANGE, NEW_FEATURE, DEFECT_FIX, EXTERNAL_INTEGRATION, DATA_MIGRATION, TEXT_CHANGE)
- `keywords`: 업무 용어 + 코드 토큰 (예: "등급", "grade", "VIP"). 입력 항목을 바꾸는 요청이면 코드에서 확인한 **항목 이름**(예: `password`)과 **그 입력을 가리키는 이름**(예: `signUp`, `SignUpRequestDTO`)을 함께 넣습니다 — 그래야 그 입력이 지나는 화면·컨트롤러·입력 항목이 필수 후보로 나옵니다
- `valueSet`: 코드값 추가면 값 집합 이름 (enum 이름, 예: MemberGrade)
- `newValues`: 추가할 값
- `policyConstant` / `newPolicyValue`: 정책값 변경이면 상수 이름과 새 값 (`ripple_find_references` 로 상수 이름 확인). 코드에 그 값의 상수가 없으면(지금은 제한이 아예 없던 입력 규칙을 새로 넣는 경우 등) POLICY_VALUE_CHANGE 를 쓰지 않고 SCREEN_CHANGE(화면 표시·입력 변경)로 냅니다. NEW_FEATURE 는 새 화면·새 업무 흐름이 생길 때만 씁니다
- `externalSystems`: 외부 연계 대상
- `questions`: 요청서만으로 알 수 없어 확인이 필요한 것 — 문장의 목록 (`["…", "…"]`). 문장에 `[확인 필요]` 는 붙이지 않습니다 (분석서에 리플이 붙입니다)

인프라·보안 요청(보안 취약점·인증서·TLS·방화벽·버전 업그레이드·서버 증설)이면 추가로
- `changeTypes` 에 SECURITY_PATCH / INFRA_UPGRADE / INFRA_CONFIG / NETWORK_POLICY / INFRA_CAPACITY 중 해당하는 것
- `infraComponents`: 바꿀 구성요소 ID — `ripple_get_infra` 로 확인한 ID 만 (없는 ID 는 거부됩니다. 서버 증설처럼 구성요소가 아니면 비워 둠)
- `environments`: 작업할 환경(DEV·STG·PRD) — 비우면 설치된 모든 환경
- `severity`: 보안 심각도(CRITICAL·HIGH·MEDIUM·LOW) — 요청서·취약점 공지에 있는 값만. 모르면 null 로 두고 `questions` 에
- `cves`, `targetVersion`: 요청서에 있으면
