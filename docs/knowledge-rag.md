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

## 파일 수집 — PDF·워드·엑셀·파워포인트·한글을 그대로 올린다

현장 문서는 마크다운으로 오지 않는다. 계약서·요구사항 정의서·회의록·절차서를 **받은 형식 그대로** 올리면, 리플이 글을 뽑아
`knowledge/ingested/DOC-xxxxxxxx.md` 로 만든다. **외부 라이브러리 없이 Java 로 직접** 읽는다 (`com.ripple.ingest`).

![지식 문서 — 여러 형식 올리기와 읽기 상태](screenshots/18-knowledge-upload.png)

| 형식 | 읽는 방법 | 살리는 구조 |
|---|---|---|
| PDF | 내용 스트림을 직접 해석해 글자마다 위치·크기를 얻고, 위치로 줄·단·표를 다시 맞춘다 | 쪽 번호(근거 위치), 큰 글씨 = 소제목, 칸 사이가 넓으면 표 칸 (` \| `) |
| 워드 docx | `word/document.xml` | 제목 스타일 → 소제목, 목록, 표(첫 행 = 머리글) |
| 엑셀 xlsx | 모든 시트(숨김 시트 제외), 공유 문자열, 날짜 서식, 수식의 계산값, 세로 병합 | 행마다 `[12행] 머리글: 값 · 머리글: 값` — 값만 떨어져 뜻을 잃지 않게 |
| 파워포인트 pptx | 슬라이드 순서대로 | 슬라이드 제목, 목록, 표, 발표자 메모 |
| 한글 hwpx | `Contents/section*.xml` | 문단, 표 |
| CSV · TXT · MD | 인코딩 자동 판별 (BOM → UTF-8 → MS949) | CSV 는 엑셀과 같은 행 표기, MD 는 소제목 |

**읽기 어려운 경우를 따로 처리한다** — 못 읽으면 지어내지 않고, 이유와 할 일을 쉬운 말로 알려 준다.

| 경우 | 처리 |
|---|---|
| 2단 편집 (계약서·논문) | 글자가 거의 지나가지 않는 세로 띠를 찾아 **왼쪽 단을 끝까지 읽고 오른쪽 단으로**. 표의 빈 칸 줄기는 단으로 보지 않음 |
| 머리말·꼬리말·쪽번호 | 쪽 위·아래에서 본문과 떨어진 줄이 여러 쪽 같은 자리에 되풀이되면 뺀다 (숫자는 무시하고 비교 — "3 / 10" = "4 / 10"). 태그 PDF 의 꾸밈 요소, `- 3 -`·`Page 3`·`3쪽` 도 |
| 줄이 꽉 차 넘어간 문장 | 한 문장으로 잇는다. 한글-한글은 붙여서 잇는다 (단어 중간 줄바꿈이 흔하고, 검색 2글자 단위가 끊기지 않게) |
| 한글 글꼴 | ToUnicode 표 → 이름 있는 CMap(UHC·UCS2) → 글리프 이름 → 내장 TrueType cmap 역추적. 끝내 모르면 깨진 글자로 세어 **깨짐 비율** 보고 (30% 넘으면 거절) |
| 인쇄·복사만 막은 암호 PDF | 열기 암호가 없으면 표준 방식(RC4·AES-128·AES-256)으로 풀어 읽음 |
| 열기 암호 PDF | 거절 — "암호를 풀고 저장해 올려 주세요" (암호를 추측하지 않음) |
| 스캔본 (글자 없이 이미지) | 거절 — "글자 인식(OCR)을 거친 PDF 나 원문 파일을" |
| 상호참조표가 깨지거나 잘린 PDF | 파일 전체에서 객체를 직접 훑어 읽힌 데까지 넣고 **확인 필요**로 표시 |
| 옛 형식 (hwp·doc·xls·ppt) | 거절 — "HWPX·새 형식·PDF 로 저장해" |
| 확장자가 틀린 파일 | 파일 앞부분(시그니처)으로 실제 형식을 판단해 읽고 알려 줌 |
| 압축 폭탄·외부 개체(XXE) | 풀린 크기·항목 수 제한, DOCTYPE 거부 |

**사람이 승인해야 검색에 들어간다** — 올린 문서는 `status: draft`. 화면에서 뽑힌 내용을 원본과 비교해 보고 **검색에 넣기**를
누르면 `approved` 가 된다. 승인 전에는 분석 근거로 쓰이지 않는다.

**근거에 원본 위치가 붙는다** — 본문 줄마다 원본 위치(`<!-- 위치: p.3 -->`)를 남겨, 검색 결과·MCP 도구 결과에
`source: "계약서.pdf 3쪽"`, `"CR대장.xlsx 시트 'CR 대장' 12행"`, `"절차.pptx 슬라이드 2"` 가 함께 나온다. 인용 검사(KNOWLEDGE_QUOTE)는 그대로.

![검색해 보기 — 원문 인용과 원본 위치](screenshots/19-knowledge-search.png)

```bash
java -jar ripple-core/target/ripple.jar ingest 받은문서폴더/            # 폴더 통째 (하위 폴더 포함) — 승인 대기로 저장
java -jar ripple-core/target/ripple.jar ingest 계약서.pdf --type contract --approve
java -jar ripple-core/target/ripple.jar knowledge approve DOC-1A2B3C4D  # 승인 (검색에 포함)
java -jar ripple-core/target/ripple.jar knowledge search 지체상금        # 결과에 '원본 계약서.pdf 1쪽'
```

- 같은 파일은 한 건 (id = 파일 내용 지문). 원본 파일은 작업 폴더(`work/knowledge-originals`)에만 둔다 — 저장소에 고객 원본이 섞여 올라가지 않게
- 파일만으로 만들 수 있는 종류: 수집 문서(`doc`)·계약·설계·회의록·보안·절차. 과거 CR·장애 이력은 실적 MD·장애 등급 같은 숫자를 사람이 채워야 해서 제외
- 시연·시험용 가상 문서 15개: [`sample-docs/`](../sample-docs/) (`python scripts/gen_ingest_samples.py` 로 다시 만듦). `ripple verify` 1-2b 절이 모두 기대한 상태로 읽히는지 검사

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
| `ripple_search_docs` | `query`, `type?` (past-cr·glossary·minutes·contract·…·doc), `k?` | 승인 문서 검색 결과 + `evidence`·`quote` (+ 수집 문서는 `source` 원본 위치) |

다음 단계: 스캔본 글자 인식(OCR) 연결, 긴 문서를 절 단위로 나눠 색인, RAG 켬/끔 비교(소요 추정 오차).

