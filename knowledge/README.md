# knowledge/ — 지식 검색(RAG) 대상 문서 (가상)

| 폴더 | 유형(type) | 내용 |
|---|---|---|
| past-crs/ | past-cr | 과거 CR 이력 — 요청·실적 MD·사후 위험도·반영 후 결함·회고 |
| glossary/ | glossary | 업무 용어 ↔ 코드·DB 용어 |
| minutes/ | minutes | 협의 회의록 |
| contracts/ | contract | 계약 조항 |

- 문서마다 YAML 머리말(메타데이터) 필수 — 규칙: `ripple-spec/knowledge-schema.yaml`
- `status: approved` 문서만 검색 색인에 들어간다 (`draft` 는 제외)
- 요구사항 기준선은 여기 넣지 않는다 — `sample-artifacts/` 에서 ID 로 정확히 조회
- 모두 가상 데이터. 재생성: `python scripts/gen_knowledge.py`
