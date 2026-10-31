# INTENT — 의도 해석

CR 요청서(일상어)를 읽고 무엇을 바꾸려는지 정리합니다.

제출 형식
- `changeTypes`: taxonomy 의 허용 코드값만 (예: CODE_VALUE_ADD, POLICY_VALUE_CHANGE, FIELD_ADD, SCREEN_CHANGE, QUERY_CHANGE, NEW_FEATURE, DEFECT_FIX, EXTERNAL_INTEGRATION, DATA_MIGRATION, TEXT_CHANGE)
- `keywords`: 업무 용어 + 코드 토큰 (예: "등급", "grade", "VIP")
- `valueSet`: 코드값 추가면 값 집합 이름 (enum 이름, 예: MemberGrade)
- `newValues`: 추가할 값
- `policyConstant` / `newPolicyValue`: 정책값 변경이면 상수 이름과 새 값 (`ripple_find_references` 로 상수 이름 확인)
- `externalSystems`: 외부 연계 대상
- `questions`: 요청서만으로 알 수 없어 확인이 필요한 것

인프라·보안 요청(보안 취약점·인증서·TLS·방화벽·버전 업그레이드·서버 증설)이면 추가로
- `changeTypes` 에 SECURITY_PATCH / INFRA_UPGRADE / INFRA_CONFIG / NETWORK_POLICY / INFRA_CAPACITY 중 해당하는 것
- `infraComponents`: 바꿀 구성요소 ID — `ripple_get_infra` 로 확인한 ID 만 (없는 ID 는 거부됩니다. 서버 증설처럼 구성요소가 아니면 비워 둠)
- `environments`: 작업할 환경(DEV·STG·PRD) — 비우면 설치된 모든 환경
- `severity`: 보안 심각도(CRITICAL·HIGH·MEDIUM·LOW) — 요청서·취약점 공지에 있는 값만. 모르면 null 로 두고 `questions` 에
- `cves`, `targetVersion`: 요청서에 있으면
