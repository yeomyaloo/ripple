# 지식 검색 (RAG)

> 메인 [README](../README.md)에서 옮긴 상세 설명.

## 구성

코드 영향은 정적 분석 그래프가 정확히 잡고, 그래프가 못 보는 **문장으로 된 지식**은 검색으로 보강한다.

| 대상 (`knowledge/`) | 쓰임 |
|---|---|
| 과거 CR 이력 40건 + 초안 2 (실적 MD · 사후 위험도 · 반영 후 결함 · 회고) | 유사 사례 → 소요 범위를 실적으로 보정 |
| 용어집 20건 (업무 용어 ↔ 코드·DB 용어) | 일상어 CR 을 코드 토큰으로 연결 |
| 회의록 · 계약 조항 샘플 | 범위 판정·협의 근거 |

- 검색: **BM25 키워드 검색을 Java 로 직접 구현** (`com.ripple.knowledge`) — API 키·외부 라이브러리 없음, 같은 질의 = 같은 결과
- 한글은 2글자 단위, 코드명은 camelCase·SNAKE_CASE 조각까지 토큰화 → "얼마 이상 무료" 로 `FREE_SHIPPING_AMOUNT` 를 찾는다
- `status: approved` 문서만 색인, 결과마다 출처 `파일:줄` 과 근거 문장 — 하네스가 원문 일치를 검사할 수 있게
- 요구사항 기준선은 대상이 아니다 (ID 로 정확히 조회 — 계약 판정은 유사도에 맡기지 않는다)
- 메타데이터 규칙: `ripple-spec/knowledge-schema.yaml` (LLM·하네스·사람이 채울 칸 구분)

```bash
java -jar ripple-core/target/ripple.jar knowledge                      # 색인 현황·메타데이터 검사
java -jar ripple-core/target/ripple.jar knowledge similar CR-001       # 유사 과거 CR + 실적
java -jar ripple-core/target/ripple.jar knowledge search 무료배송 기준   # 전체 검색 (--type glossary 등)
```

## 하네스 연결 (3단계)

![유사 과거 CR 실적 — 세션 상세 '위험도·소요' 탭](screenshots/precedent-card.png)

| 연결 지점 | 누가 | 하는 일 |
|---|---|---|
| EFFORT_BASIS | **하네스** | CR 원문 + INTENT 키워드로 유사 과거 CR 을 자동 검색 → 실적 MD·사후 위험도·결함·회고를 참고 범위 옆에 **병기** (계산식은 그대로) |
| COHERENCE C9 | **하네스** | 실적 중앙값이 참고 범위의 0.5배 미만 / 1.5배 초과면 경고 — 영향 누락이나 단위값 오류 신호 |
| SCOPE · IMPROVE | 에이전트 | `ripple_search_docs` 로 계약 조항·회의록을, `ripple_similar_crs` 로 과거 판정·회고를 찾아 `knowledgeRefs` 로 인용 |
| KNOWLEDGE_QUOTE 게이트 | **하네스** | 인용이 승인 문서의 실제 줄이고 원문 글자 그대로인지 검사 — 틀리면 원문을 보여 주며 거부 |
| 분석서 | 하네스 | 6절에 "유사 과거 CR 실적" 표·회고, 3·7절에 참고한 지식 문서 |

- 유사 사례는 **LLM 이 고르지 않는다** — BM25 점수 × 변경유형 겹침으로 하네스가 정하고, 1위 점수의 60% 미만·절대 10점 미만은 버린다 (`knowledge-schema.yaml` `precedent`)
- 근거 수준 **PRECEDENT** = 과거 사례 참고. 코드 근거(L3·L2)보다 낮게 취급하고 범위 판정의 주 근거로 쓰지 않는다
- 검증(`verify` 6-2): 유사 CR 적중률 1위 15/15 · 3위 내 15/15, 실적 병기 15/15 CR, C9 경고 0건
  - 주의: 과거 CR 데이터가 가상이라 쉬운 조건이다. 실데이터에서 다시 재야 한다

## MCP 도구 (12 → 14종)

| 도구 | 입력 | 결과 |
|---|---|---|
| `ripple_similar_crs` | `sessionId` 또는 `text`, `changeTypes?`, `k?` | 유사 과거 CR + 실적·위험도·결함·본문, `evidence`·`quote` |
| `ripple_search_docs` | `query`, `type?` (past-cr·glossary·minutes·contract), `k?` | 승인 문서 검색 결과 + `evidence`·`quote` |

다음 단계: 지식 문서 목록 화면, 문서 업로드 → LLM 초안 → 승인 흐름, RAG 켬/끔 비교(소요 추정 오차).

