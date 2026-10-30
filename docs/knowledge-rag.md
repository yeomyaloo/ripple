# 지식 검색 (RAG)

> 메인 [README](../README.md)에서 옮긴 상세 설명.

## 구성

코드 영향은 정적 분석 그래프가 정확히 잡고, 그래프가 못 보는 **문장으로 된 지식**은 검색으로 보강한다.

| 대상 (`knowledge/`) | 쓰임 |
|---|---|
| 과거 CR 이력 40건 (실적 MD · 사후 위험도 · 반영 후 결함 · 회고) | 유사 사례 → 소요 범위를 실적으로 보정 |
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

다음 단계: MCP 도구 2종(`ripple_similar_crs`, `ripple_search_docs`), 소요 계산에 유사 실적 범위 병기, 근거 수준 PRECEDENT, 대시보드 탭, RAG 켬/끔 효과 측정.

