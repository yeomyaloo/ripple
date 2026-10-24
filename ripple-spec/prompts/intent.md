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
