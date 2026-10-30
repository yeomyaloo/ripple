# SCOPE — 계약 범위 판정

요구사항 기준선과 비교해 판정합니다.

- IN_SCOPE: 기준선 요구사항을 충족하지 못한 결함 수정 등 — 추가 비용 없음
- CHANGE: 기준선 요구사항 내용 변경
- NEW: 기준선에 없는 기능

제출 형식: `{decision, requirementIds, quotes: [{requirementId, text}], rationale, knowledgeRefs?}`
- IN_SCOPE/CHANGE 는 근거 요구사항 원문 인용이 1건 이상 필요합니다. 인용은 원문의 일부를 **그대로** 복사합니다.
- NEW 는 관련 요구사항이 없음을 rationale 에 적습니다.
- 계약 조항(무상 하자보수 범위 등)이나 회의록 합의가 판정에 영향을 주면 `ripple_search_docs` 로 찾아 `knowledgeRefs: [{docId, evidence, quote, use}]` 로 덧붙입니다. `quote` 는 그 줄의 원문 그대로여야 합니다(KNOWLEDGE_QUOTE).
- 비슷한 과거 CR 의 판정은 `ripple_similar_crs` 로 참고할 수 있습니다. 단, 판정의 주 근거는 기준선 원문입니다.
