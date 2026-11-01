# 결과 형식 (result.json)
{
  "crId": "CR-xxx",
  "startedAt": 1730000000,          // date +%s
  "finishedAt": 1730000000,
  "changeTypes": ["..."],           // 자유 기술 가능
  "externalSystems": ["..."],
  "impacts": [
    {"kind": "SOURCE", "target": "src/main/java/com/example/shop/.../X.java", "change": "무엇을 고치는지", "evidence": "src/main/java/.../X.java:12", "newItem": false}
  ],
  "scope": "IN_SCOPE | CHANGE | NEW",
  "scopeReason": "근거 요구사항 ID와 이유",
  "risk": "HIGH | MEDIUM | LOW",
  "riskReason": "...",
  "effortMd": {"min": 0.0, "max": 0.0},
  "requirements": ["REQ-..."], "tcs": ["TC-..."],
  "interfaces": ["IF-..."], "batches": ["BAT-..."],
  "incidents": ["INC-..."],
  "advisories": [{"id": "ADV-...", "verdict": "AFFECTED | NOT_AFFECTED | UNKNOWN"}],
  "procedures": ["PRC-...", "STD-..."],
  "questions": ["고객에게 확인할 것"]
}

## impacts.kind 와 target 표기
- SOURCE: sample-project 기준 파일 경로 (예: src/main/java/com/example/shop/member/MemberGrade.java, pom.xml)
- SQL: 매퍼이름.쿼리id (예: NoticeMapper.selectNotices)
- SCREEN: 화면 ID (예: SCR-MBR-001)
- TABLE: 테이블명 (예: TB_MEMBER)
- CODE: 공통코드 그룹 ID (예: MEMBER_GRADE)
- SERVER: 서버 ID (sample-infra/inventory.yaml 의 id)
- COMPONENT: 구성요소 ID (inventory.yaml 의 components id)
- NETWORK: 방화벽 규칙 ID (예: FW-001)
- evidence: "파일경로:줄번호" — 앱은 sample-project 기준 경로, 인프라는 inventory.yaml:줄번호. 새로 만드는 파일은 evidence null, newItem true.

## 범위 판정 기준
- IN_SCOPE: 기준선 요구사항 미충족 결함·기준선 내 조정 — 추가 비용 없음
- CHANGE: 기준선 요구사항의 내용 변경 — 유상 협의
- NEW: 기준선에 없는 기능 — 유상 협의
