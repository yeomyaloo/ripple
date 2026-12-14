# SCOPE — 계약 범위 판정

요구사항 기준선과 비교해 판정합니다. 먼저 아래 **세 질문**에 차례로 답하고(`boundary`), 그 답대로 판정합니다.
리플은 판정이 세 질문의 답과 맞는지, 앞 단계(의도 해석)와 어긋나지 않는지 확인합니다 (SCOPE_BOUNDARY).

1. **기준선이 이미 요구하는 일인가?** (`withinBaseline`)
   기준선대로 동작하지 않는 결함을 고치거나, 기준선에 정해진 운영 작업(보안 조치·인증서 갱신·접속 허용 등)이면 `true` → **IN_SCOPE**
2. **기존 기능이 하지 않던 새 동작이 필요한가?** (`newCapability`)
   새 업무 흐름, 새 조작 기능, 기존 연계에 없는 새 외부 연계(새 기관·새 수단)가 필요하면 그 내용을 한 문장으로 → **NEW**
   관련 요구사항이 있어도, 그 요구사항이 정한 기능이 하지 않던 동작을 더하는 것이면 NEW 입니다.
3. **기준선 문장 하나의 값·항목만 바꿔 쓰면 요청을 다 설명할 수 있는가?** (`rewrite`)
   된다면 그 문장을 원문 그대로(`before`)와 바꾼 문장(`after`)으로 적습니다 → **CHANGE**
   값(기간·금액·횟수·버전·대수), 목록의 항목(표시 항목·검색 조건·코드값), 정렬·건수처럼 이미 있는 기능의 설정이 바뀌는 경우입니다.

판단이 어려운 예 (이 프로젝트의 CR 이 아닌 일반 예시)
- 비밀번호 최소 길이를 8자에서 10자로 → 값만 바뀜 → CHANGE
- 게시판 목록에 '첨부 여부' 열 추가 → 표시 항목이 늘어남 → CHANGE
- 알림을 문자로도 보내기 (문자 발송 업체와 새로 연동) → 새 외부 연계 → NEW
- 게시글을 '임시 저장'했다가 나중에 올리기 → 기존 등록 기능이 하지 않던 동작 → NEW
- 기준선에 '30분 뒤 자동 로그아웃'인데 로그아웃이 안 됨 → 결함 → IN_SCOPE

규칙과 다르게 판정해야 할 특별한 사정(계약 조항·회의록 합의 등)이 있으면 `boundary.override` 에 사유를 적습니다. 이 경우 담당자 확인 대상이 됩니다.

제출 형식: `{decision, boundary: {withinBaseline, newCapability, rewrite, override?}, requirementIds, quotes: [{requirementId, text}], rationale, knowledgeRefs?}`
- `boundary` 의 세 답은 모두 적습니다. 해당하지 않는 답은 이렇게 적습니다:
  - `withinBaseline`: `true` 또는 `false`
  - `newCapability`: 새 동작을 적은 한 문장, 없으면 `null`
  - `rewrite`: `{requirementId, before, after}` — 고쳐 쓴 요구사항 번호, 원문 그대로, 바꾼 문장. 없으면 `null`
- IN_SCOPE/CHANGE 는 근거 요구사항 원문 인용이 1건 이상 필요합니다. 인용은 원문의 일부를 **그대로** 복사합니다.
- NEW 는 관련 요구사항이 없거나, 있어도 새 동작이 필요한 이유를 rationale 에 적습니다.
- 계약 조항(무상 하자보수 범위 등)이나 회의록 합의가 판정에 영향을 주면 `ripple_search_docs` 로 찾아 `knowledgeRefs: [{docId, evidence, quote, use}]` 로 덧붙입니다. `quote` 는 그 줄의 원문 그대로여야 합니다(KNOWLEDGE_QUOTE).
- 비슷한 과거 CR 의 판정은 `ripple_similar_crs` 로 참고할 수 있습니다. 단, 판정의 주 근거는 기준선 원문입니다.
- 인프라·보안 요청은 비기능 요구사항(REQ-INF·REQ-SEC·REQ-OPR)과 계약 제8조(보안·인프라 작업)로 판정합니다.
  보안 패치·설정 강화(같은 메이저 버전)와 기준선 미충족 보안 설정은 IN_SCOPE(질문 1), 메이저 업그레이드·증설처럼 기준선 구성의 값을 바꾸면 CHANGE(질문 3) 입니다.
