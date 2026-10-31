# Ripple 설계 요약 (v0.2 · 2주차)

## 원칙

| 원칙 | 구현 |
|---|---|
| LLM 은 판단, 숫자는 코드 | 의도 해석·영향 추적·범위 판정·개선 의견만 에이전트. 위험도·소요·산출물 매핑은 하네스 규칙 |
| 근거 없는 결과 금지 | 영향 항목마다 `evidence`(경로:줄) 필수·실존 검사, 범위 판정은 요구사항 원문 인용 필수 |
| 모드가 달라도 같은 동작 | `ripple-spec/` 단일 정의 + `RippleEngine` 단일 엔진 + `RippleTools` 단일 도구 구현 + specHash |
| 총액은 사람이 확정 | 참고 MD 범위·역할 배분·근거 문장까지. 단가·금액 칸은 비움 |
| 측정 가능 | 제출·거부·결과·정답셋 대비 정확도를 `work/metrics.jsonl` 에 기록 |
| 규칙은 문장이 아니라 구조로 | 프롬프트 당부 대신 게이트(스키마·실존·근거·커버리지·인용)로 강제 |

## 게이트

| 게이트 | 단계 | 검사 |
|---|---|---|
| CR_TEMPLATE | INTAKE | 필수 항목, 형식(CR-000, 날짜), 허용 값(긴급도), 길이 |
| SCHEMA | INTENT/TRACE/SCOPE/IMPROVE | `analysis.schema.json` — 허용 코드값(taxonomy) 포함 |
| TARGET_EXISTS | TRACE | 파일·SQL(Mapper.id)·화면ID·테이블·공통코드 그룹 실존 (신규는 newItem) |
| EVIDENCE_EXISTS | TRACE | 기존 대상은 근거 필수 |
| EVIDENCE_VALID | TRACE | 근거 파일 실존, 줄 번호 범위, 소스 항목은 같은 파일 |
| CANDIDATE_COVERAGE | TRACE | 필수 후보는 impacts 에 넣거나 excluded 에 사유 |
| REQUIREMENT_EXISTS | SCOPE | 요구사항 ID 실존 |
| QUOTE_MATCH | SCOPE | 인용이 기준선 원문의 일부와 정확히 일치, IN_SCOPE/CHANGE 는 1건 이상 |
| KNOWLEDGE_QUOTE | SCOPE/IMPROVE | 지식 문서 인용(knowledgeRefs)이 승인 문서·실제 줄·원문 글자 그대로 |

## 위험도 (rules/risk-rules.yaml)

앱 8개 + 인프라 5개 요인 합 → 9점 이상 상, 5점 이상 중, 그 외 하. 인프라 요인(보안 심각도·서비스 중단·운영 서버 작업·되돌리기 난이도·앱 결합)은 앱 CR 이면 0점이라 기존 판정이 바뀌지 않는다.
영향 범위(항목 수), 금액·결제 로직(토큰), DB 구조(신설 3 / 변경 2), 데이터 이관, 코드값 동기화(필수 위치 4곳 이상), 신규 구성요소, 외부 연계, 산출물 수정 부담.

## 추가 소요 (rules/effort-reference.yaml)

`Σ(영향 항목 × 종류별 [최소,최대] MD) + 산출물 수정 + 회귀 TC` → 관리·버퍼 10~20% → 참고 범위. 외부 연계는 "별도 협의". 모든 단위값은 가정치.

## 정합성 점검 (경고만)

C1 범위 내↔신규 기능, C2 결함↔유상, C3 신규↔신규 구성요소 없음, C4 코드값 추가↔공통코드 없음, C5 컬럼 변경↔SQL 없음, C6 외부 연계↔대상 없음, C7 정책값 변경↔새 값 없음, C8 위험 상↔소요 작음.

## 산출물 매핑 (rule-v1)

- CHANGE: 범위 판정의 요구사항 + 영향 화면의 화면설계서 + 그 요구사항의 TC
- NEW: 영향 화면의 대표 요구사항(기준선 근거 없음)
- IN_SCOPE(결함): 기준선 문서는 그대로, 해당 요구사항 TC 재수행
- 회귀: 영향 화면의 나머지 TC + RTM 상 영향 프로그램에 걸린 TC
