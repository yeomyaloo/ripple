# 리플(Ripple) — 변경요청(CR) 영향도 자동 분석

> 사내 AI 업무혁신 콘테스트 출품작. 일상어로 쓴 CR 요청서를 받아 **영향 범위 → 계약 범위 판정 → 위험도 → 추가 소요 근거 → 영향도 분석서**까지 만든다.
> 핵심 원칙: **LLM 은 판단만, 숫자·순서·검증은 하네스(코드)가 강제**한다. 근거 없는 칸은 지어내지 않고 `[확인 필요]` 로 남긴다.

## 문제 상황

SI 운영·유지보수에서 CR 이 들어오면 담당자가 소스·SQL·화면·테이블·공통코드를 일일이 뒤져 영향 범위를 잡고, 요구사항 기준선과 비교해 "범위 내인지 유상 변경인지"를 판단하고, 공수를 추정해 협의한다.

- 등급·결제수단 같은 **코드값이 enum·switch·SQL CASE·화면·CHECK·공통코드에 흩어져** 있어 한 곳만 빠져도 장애가 난다
- 범위 판정 근거(기준선 원문)가 남지 않아 **유상/무상 협의가 말싸움**이 된다
- 공수가 사람마다 달라 **견적 근거를 설명하기 어렵다**

리플은 이 과정을 10단계 하네스로 고정해, 같은 CR 이면 누가 돌려도 같은 근거와 같은 계산이 나오게 한다.

## 10단계 하네스 흐름

| # | 단계 | 수행 | 산출 | 게이트 |
|---|---|---|---|---|
| 1 | INTAKE | 하네스 | CR 표준 JSON (xlsx/json) | 양식 검증 |
| 2 | INTENT | 에이전트 | 변경유형·키워드·값 집합·정책 상수·확인사항 | 스키마(허용 코드값) |
| 3 | TRACE | 에이전트 + 그래프 도구 | 영향 소스·SQL·화면·테이블·공통코드 (+ 제외 사유) | 스키마, 대상 실존, 근거 존재·유효(파일·줄 실존), **필수 후보 커버리지** |
| 4 | SCOPE | 에이전트 | IN_SCOPE / CHANGE / NEW + 요구사항 원문 인용 | 요구사항 실존, **인용 원문 일치** |
| 5 | ARTIFACT_MAP | 하네스 | 수정할 요구사항·화면설계·TC·회귀 TC | — |
| 6 | RISK | 하네스 | 상/중/하 + 8개 요인 점수 | — |
| 7 | EFFORT_BASIS | 하네스 | 참고 MD 범위·역할 배분·비용 근거 (**단가·금액은 비움**) | — |
| 8 | IMPROVE | 에이전트 | 개선 방향(참고 의견) | 스키마 |
| 9 | COHERENCE | 하네스 | `[확인 필요]` 빈칸 수, 단계 간 모순 8종 — 경고만 | — |
| 10 | REPORT | 하네스 | 영향도 분석서(Markdown) + 지표 + 분석 저널 + 결정 기록 | — |

- 순서를 건너뛴 제출, 하네스 단계에 대한 에이전트 제출은 **거부**되고, 거부 사유가 에이전트에게 그대로 돌아가 스스로 고쳐 다시 낸다 (거부 횟수 = 지표).
- **정적 분석 그래프**: 외부 라이브러리 없이 JDK 내장 javac 파서로 Java 구문 트리(호출·enum·switch·상수·리터럴·컨트롤러→템플릿)를 만들고, MyBatis XML(테이블·컬럼·리터럴·include)·템플릿 하드코딩·DDL CHECK·공통코드를 묶어 **값 집합**(enum ≈ CHECK ≈ 공통코드)을 만든다.
- **필수 후보 규칙**(결정론):
  - `CODE_VALUE_ADD` → 같은 값 집합의 값을 2개 이상 나열하는 모든 곳 + 정의
  - `POLICY_VALUE_CHANGE` → 상수 정의 + 같은 값이 단위와 함께 중복 하드코딩된 문구(예: `CANCEL_LIMIT_DAYS=7` ↔ "7일 이내")
  - TRACE 에서 필수 후보를 빼먹으면 "누락 의심: 위치·이유"로 거부. 넣거나 `excluded` 에 사유를 적어야 통과
- **근거 수준**: L3 그래프 확인 / L2 줄 인용 / L1 주장 / NEW 신규 — 올려 잡지 않는다
- **기록**: `work/decisions.tsv`(한 줄 = 한 결정, append-only, 수식 주입 방지), `work/journal/`(세션당 저널, 핵심 발견), `work/metrics.jsonl`(지표)

## 실행 모드

| 모드 | 진입점 | 필요 조건 | 용도 |
|---|---|---|---|
| 채팅 | `java -jar ripple-core/target/ripple.jar mcp` | Claude 데스크톱 / Claude Code | 대화형 분석, **API 키 없이** 테스트 |
| API | `java -jar ripple-core/target/ripple.jar api CR-001` | 환경변수 `ANTHROPIC_API_KEY` | 자동·일괄 처리, 토큰 사용량 기록 |
| 대시보드 | `java -jar ripple-core/target/ripple.jar dashboard` → http://localhost:8787 | JDK 17+ | 지표·CR 목록·세션 상세·하네스 기록·CR 접수/실행 화면 |
| CLI | `verify` / `replay` / `validate-cr` / `export-skill` | JDK 17+ | 검증·재생·양식 검사·스킬 생성 |

모든 모드가 같은 정의 원본(`ripple-spec/`)·같은 엔진(`RippleEngine`)·같은 도구 구현(`RippleTools`)을 쓰고, 세션마다 **스펙 지문(specHash)** 을 기록해 같은 스펙으로 동작했음을 증명한다.

채팅 모드 등록 예시는 [`.mcp.json.example`](.mcp.json.example), 사용법은 [`skills/ripple-cr-analysis/SKILL.md`](skills/ripple-cr-analysis/SKILL.md)(스펙에서 자동 생성) 참고.

## 지표 (`ripple verify` 결과)

정답셋 재생 = 에이전트 단계에 정답을 넣고 하네스 전 단계를 실제로 실행한 결과다. 영향 범위 재현율은 정답 입력이라 1.00 이 당연하고, 의미 있는 수치는 아래다.

| 지표 | 값 | 의미 |
|---|---|---|
| 위험도 규칙 일치율 | **13/15 (87%)** | 규칙 점수 vs 사람 판정. 불일치: CR-005(카카오페이, 규칙 상/사람 중), CR-008(쿠폰 재사용 결함, 규칙 하/사람 중) → 보정 검토 |
| 그래프 후보 재현율 | **0.98 (59/60)** | 정답 수정 대상 60곳 중 그래프 후보에 포함된 비율. 놓친 1곳: `pom.xml` 라이브러리 추가(CR-009) |
| 필수 후보 정밀도 | **1.00 (27/27)** | 하네스가 "반드시 처리하라"고 강제한 곳이 모두 정답 — 오탐으로 에이전트를 괴롭히지 않음 |
| 필수 후보가 바로 잡은 비율 | 0.45 | 정답 중 규칙만으로 강제된 비율 (나머지는 에이전트 판단 + 후보 탐색) |
| 산출물 매핑 정밀도 / 재현율 | 0.87 / 0.82 | rule-v1, 3주차 개선 대상 |
| 게이트 시험 | 통과 | 순서 위반·하네스 단계 제출·허용 외 코드값·필수 후보 누락·없는 줄 번호·원문과 다른 인용을 모두 거부 |
| 테스트 | 16건 통과 | 순서 강제, 하네스 단계 거부, 결정론, 누락 게이트, 근거 줄 검사, 인용 검사, 값 집합·정책값 후보, 정합성, 스펙 지문, CR 양식, 대시보드 API·지침, 재시작 후 세션 이어 하기 |

예: CR-001(VIP 등급 신설) 필수 후보 11곳 = 정답 11곳 — enum, 등급 산정·할인·적립 switch, 통계 SQL CASE, 화면 4개(콤보·배지·선택·혜택 안내), CHECK 제약, 공통코드.

> 주의: INTENT 키워드는 가정치(`cr/eval/intent-keywords.json`)다. 실제 LLM 출력으로 다시 측정해야 한다. 소요 단위값(`ripple-spec/rules/effort-reference.yaml`)도 가정치이며 팀 경험치로 보정한다.

## 빠른 시작

```bash
# 1) 빌드 (JDK 17+, Maven)
cd ripple-core && mvn package && cd ..

# 2) 전체 검증 — "검증 통과" 와 지표 출력
java -jar ripple-core/target/ripple.jar verify --root .
#   Windows 에서 한글이 깨지면: chcp 65001 후 java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar ...

# 3) 정답셋 재생 → work/reports/ 에 영향도 분석서 생성
java -jar ripple-core/target/ripple.jar replay CR-001

# 4) CR 요청서 양식 검사 (xlsx 양식: cr/template/cr-input-template.xlsx)
java -jar ripple-core/target/ripple.jar validate-cr cr/cases/CR-003.xlsx

# 5) 채팅 모드: .mcp.json.example 을 .mcp.json 으로 복사 후 Claude Code 에서 "CR-003 영향도 분석해줘"
```

## 대시보드

```bash
java -jar ripple-core/target/ripple.jar dashboard            # http://localhost:8787 (127.0.0.1 에만 열림)
java -jar ripple-core/target/ripple.jar dashboard --port 9000
```

| 화면 | 내용 |
|---|---|
| 개요 | 위험도 규칙 일치율, 그래프 후보 재현율, 필수 후보 정밀도, 산출물 매핑, 근거 수준(L3) 비율, 거부 횟수 · 위험도 점수 규칙 vs 사람 차트 · 범위 판정 분포 · CR별 참고 소요 범위 · 후보 품질 표 |
| CR 목록 | 검색·범위 판정·위험도 필터, CR별 최근 분석 결과, 건별/전체 정답 재생 |
| 세션 상세 | 10단계 진행(거부 표시), 진행 중이면 '지금 할 일'(현재 단계 지시문·최근 거부 사유), 영향 범위(근거 수준·확인 후 제외·그래프 후보), 계약 범위(원문 인용), 위험도 요인·참고 소요·역할 배분, 산출물, 정합성·확인 필요, 하네스 기록, 분석서(Markdown 받기) |
| CR 접수·실행 | xlsx/json 업로드 → INTAKE 양식 검증 → 정답 재생 / 세션 시작(채팅 모드로 이어서) / API 실행(키 있을 때) |
| 하네스 기록 | `work/decisions.tsv` 검색·필터 |
| 하네스 지침 | 원칙 6가지, 10단계별 지시문·게이트(설명 포함)·사용 도구, 위험도 요인·소요 단위표, 시스템 지시문, 허용 코드값, MCP 도구 12종 — 모두 `ripple-spec/` 원본 그대로 (`/api/guide`) |

화면 소스는 `ripple-web/`(React + TypeScript + Vite)이고, 빌드 결과가 `ripple-core/src/main/resources/web/` 에 들어가 jar 에 포함된다.
그래서 **Node 없이 `java -jar` 하나로** 화면까지 뜬다. 화면을 고칠 때만 Node 가 필요하다.

```bash
cd ripple-web
npm install
npm run dev     # http://localhost:5173 — /api 는 8787 의 ripple.jar dashboard 로 프록시
npm run build   # → ripple-core/src/main/resources/web/ (커밋 대상) → ripple-core 다시 mvn package
```

Windows 에서는 `scripts\setup-and-push.bat` 으로 빌드 → 검증 → 커밋 → push 를 한 번에 할 수 있다.

## 폴더 구조

```
ripple/
├─ ripple-spec/                단일 정의 원본 (manifest 지문으로 무결성 확인)
│  ├─ manifest.yaml            protocolVersion, 파일 목록, sha256, specHash (자동 생성)
│  ├─ workflow.yaml            10단계 상태머신·수행 주체·게이트
│  ├─ tools.yaml               MCP 도구 12종
│  ├─ schemas/analysis.schema.json   에이전트 단계 제출 형식
│  ├─ prompts/                 system + 단계별 4개
│  ├─ rules/                   risk-rules(8요인), effort-reference(단위 MD), rate-card(단가 null)
│  └─ cr-template.yaml · taxonomy.yaml · project.yaml · api.yaml
├─ ripple-core/                Java 17 / Maven, 런타임 의존성 Jackson·SnakeYAML 만
│  └─ src/main/java/com/ripple/
│     ├─ engine/   상태머신(RippleEngine)·게이트·스키마·CR 양식
│     ├─ graph/    javac 기반 정적 분석 그래프·필수 후보·참조·화면 단면
│     ├─ harness/  산출물 매핑·위험도·소요·정합성·분석서·정답 평가
│     ├─ log/      결정 기록·분석 저널·지표
│     ├─ tools/ mcp/ api/ cli/   도구 구현, MCP 서버, API 오케스트레이터, CLI
│     ├─ web/      대시보드 API 서버 (JDK 내장 HttpServer, /api/*)
├─ ripple-web/                 대시보드 화면 (React + TypeScript + Vite) → 빌드 결과는 ripple-core 리소스로
├─ sample-project/             가상 "회원·주문 관리" (Spring Boot + MyBatis + Thymeleaf + H2)
├─ sample-artifacts/           요구사항 기준선 26 · 화면설계서 16 · 프로그램목록 · 테이블정의서 · TC 34 · RTM (xlsx)
├─ cr/                         template(입력 양식 xlsx) · cases(가상 CR 15건) · gold(정답셋 15) · eval(INTENT 가정치)
├─ skills/ripple-cr-analysis/  SKILL.md (export-skill 로 생성, 손 편집 금지)
├─ scripts/                    더미 데이터·산출물·CR 재생성, 빌드·push 스크립트
├─ docs/                       설계 요약, 채팅 모드 안내
└─ work/                       실행 결과 (git 제외)
```

## 일정

| 주차 | 내용 | 상태 |
|---|---|---|
| 1주차 | 샘플 프로젝트·가상 산출물·가상 CR 15건·정답셋, 하네스 골격, 채팅 모드(MCP) | ✅ |
| 2주차 | 정적 분석 그래프, 필수 후보·근거 유효 게이트, 정합성 점검, 근거 수준, 결정 기록·저널·스킬 생성, 대시보드 화면 | ✅ |
| 3주차 | 실제 LLM 으로 15건 채팅 모드 실행(키워드 가정치 교체), 산출물 매핑 정교화, 회사 양식 분석서, 담당자 피드백 연동, 위험도 규칙 보정 | 예정 |
| 4주차 | API 모드 동등성 시험, 반복 실행 일치율, 설치 없이 실행(jpackage), 발표 자료 | 예정 |

## 가상 데이터 원칙

- 시스템·산출물·CR·요청자·회원은 **모두 가상**이다. 고객사 실명·개인정보·대외비를 넣지 않는다.
- 더미 이메일은 `example.com`, 연락처는 `010-0000-xxxx` 형식의 가상 번호다.
- API 키는 **환경변수로만** 받고 파일에 저장하지 않는다.
- 샘플 프로젝트의 결함(재고 검증 누락, 쿠폰 재사용)과 하드코딩은 분석 실험을 위해 **의도적으로** 넣은 것이다.
