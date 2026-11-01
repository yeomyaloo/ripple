# knowledge/ — 지식 검색(RAG) 대상 문서 (가상)

| 폴더 | 유형(type) | 내용 |
|---|---|---|
| past-crs/ | past-cr | 과거 CR 이력 — 요청·실적 MD·사후 위험도·반영 후 결함·회고 |
| glossary/ | glossary | 업무 용어 ↔ 코드·DB 용어 |
| minutes/ | minutes | 협의 회의록 |
| contracts/ | contract | 계약 조항 · SLA · 단가표 |
| design/ | design | 아키텍처 정의서 · 데이터 표준 사전 |
| incidents/ | incident | 장애 이력 — 영향 프로그램·화면·구성요소·연계·배치 (리플이 영향 범위와 겹치는 장애를 찾아 보여 줌) |
| security/ | security | 보안 점검 결과서 · 취약점 공지(영향 버전 범위 — 리플이 운영 환경 버전과 대조) |
| procedures/ | procedure | 배포 절차서 · 작업계획서 양식 · DB 작업 절차 · 개발 표준 |

- 문서마다 YAML 머리말(메타데이터) 필수 — 규칙: `ripple-spec/knowledge-schema.yaml`
- `status: approved` 문서만 검색 색인에 들어간다 (`draft` 는 제외)
- 요구사항 기준선·인터페이스·배치·CR 관리대장·타임시트는 여기 넣지 않는다 — `sample-artifacts/` 에서 ID 로 정확히 조회
- 모두 가상 데이터. 재생성: `python scripts/gen_knowledge.py` → `python scripts/gen_docs.py`
