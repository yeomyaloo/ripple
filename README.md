<div align="center">

<img src="docs/assets/ripple-logo.svg" width="88" alt="Ripple 로고" />

# 리플 (Ripple)

**변경요청(CR) 한 장을 넣으면, 영향 범위·계약 범위·위험도·추가 소요·작업 일정이 담긴 영향도 분석서가 나온다.**
**앱 수정뿐 아니라 보안 취약점·인증서·방화벽·버전 업그레이드·서버 증설 같은 인프라 변경도 같은 흐름으로.**

LLM 은 판단만 하고, 숫자·순서·검증은 하네스(코드)가 강제한다. 근거 없는 칸은 지어내지 않고 `[확인 필요]` 로 남긴다.

![Java 17](https://img.shields.io/badge/Java-17-2f6fde?logo=openjdk&logoColor=white)
![React 18](https://img.shields.io/badge/React-18-2f6fde?logo=react&logoColor=white)
![Unit tests](https://img.shields.io/badge/unit%20tests-41%20passed-1f8a4c)
![UI tests](https://img.shields.io/badge/UI%20tests-43%2F43-1f8a4c?logo=playwright&logoColor=white)
![MCP](https://img.shields.io/badge/MCP-16%20tools-6b5bd2)
![No API key needed](https://img.shields.io/badge/API%20key-optional-555)
![Data](https://img.shields.io/badge/data-100%25%20synthetic-555)

<sub>사내 AI 업무혁신 콘테스트 출품작 · 모든 데이터는 가상</sub>

</div>

<br/>

![리플 대시보드 — 개요](docs/screenshots/00-hero-overview.png)

## 한눈에

| 지금은 | 리플을 쓰면 |
|---|---|
| CR 양식을 채우고 AI 에게 줄 프롬프트를 고민해야 한다 | **그냥 한두 문장으로 말하면** 요청서 초안을 만들고, 단계마다 이번 CR 에 맞는 지시문(후보·기준선 원문·과거 회고)을 **하네스가 자동 조립**한다 |
| 담당자가 소스·SQL·화면·테이블·공통코드를 **일일이 뒤져** 영향 범위를 잡는다 | 정적 분석 그래프가 후보를 뽑고, **빠뜨리면 하네스가 거부**한다 (`파일:줄` 근거 필수) |
| "범위 내냐 유상이냐"가 **말싸움**이 된다 | 요구사항 기준선 **원문을 인용**해 판정하고, 인용이 원문과 다르면 거부한다 |
| 공수가 사람마다 다르다 | 13개 요인 위험도·단위 MD 표로 **같은 CR 이면 같은 숫자** (단가·금액은 사람이 확정) |
| 보안 패치·DB 업그레이드는 "인프라 일"이라 영향 분석 없이 들어간다 | **운영 환경 구성 목록**(서버·구성요소·방화벽)에서 작업할 서버를 빠짐없이 뽑고, 이중화 정보로 **서비스 중단 여부·시간**, 앱 재빌드 필요 여부를 계산한다 |
| 인터페이스 정의서·장애 이력·보안 공지를 따로 뒤진다 | 인터페이스·배치·**과거 장애**·**취약점 공지**·절차서를 영향 범위와 **ID 로 겹쳐** 자동으로 붙인다 (예: 결제 변경 → PG 연계 시험 + 결제 지연 장애의 재발 방지, CVE → 운영 설치 버전이 영향 범위인지) |
| "언제 끝나요?"에 답이 없다 | 역할별 공수 ÷ 인원, **변경관리위원회·정기 점검 시간·변경 동결**까지 반영해 **운영 반영 예정일**을 내고 희망일과 비교한다 (보안 긴급은 평일 야간) |
| 비슷한 일을 예전에 얼마나 들였는지 아무도 기억 못 한다 | 과거 CR 실적·회고를 **하네스가 자동으로 찾아 소요 옆에 병기**하고, 차이가 크면 경고한다 |
| 고객에게 줄 보고서를 따로 만든다 | 담당자가 검토·승인하면 **KPI 화면이 들어간 PDF·엑셀**이 버튼 한 번에 나온다 |
| 판단 과정이 남지 않는다 | 모든 제출·거부·계산을 **결정 기록·분석 저널**로 남기고, 화면에서 다시 본다 |

## 숫자로 보면

<table>
<tr>
<td align="center"><h2>0.99</h2>후보 재현율 (앱+인프라)<br/><sub>정답 수정 대상 89곳 중 88곳</sub></td>
<td align="center"><h2>1.00</h2>필수 후보 정밀도<br/><sub>강제한 27곳 모두 정답</sub></td>
<td align="center"><h2>17/20</h2>위험도 규칙 일치<br/><sub>사람 판정 대비 85%</sub></td>
<td align="center"><h2>43/43</h2>화면 테스트 통과<br/><sub>데스크톱·모바일·다크</sub></td>
</tr>
</table>

<sub>가상 "회원·주문 관리" 시스템과 가상 CR 20건(앱 15 + 인프라·보안 5)·정답셋 기준 (`ripple verify`). 상세: [docs/harness.md](docs/harness.md#지표-ripple-verify-결과)</sub>

## 어떻게 동작하나

![리플 동작 흐름 — 10단계 하네스](docs/assets/ripple-flow.png)

<sub>AI 가 순서를 건너뛰거나 규칙을 어기면 리플이 이유와 함께 돌려보내고, AI 가 고쳐서 다시 냅니다.</sub>

## 화면

| | |
|---|---|
| ![고객 보고서](docs/screenshots/thumbs/12-client-report.png) | ![검토·승인](docs/screenshots/thumbs/07b-session-review.png) |
| **고객 보고서** — KPI·차트 + 본문, 버튼 한 번에 PDF·엑셀 (탭별 내려받기도) | **검토·승인** — 판정 수정(사유 필수)·확정 공수·단가 → 승인하면 '확정' 도장 |
| ![분석 상세](docs/screenshots/00-hero-session.png) | ![위험도·공수](docs/screenshots/thumbs/04-session-risk-effort.png) |
| **분석 상세** — 진행 단계, 무상·유상·위험도·공수 요약 | **위험도·공수** — 위험 요인 점수, 공수 범위, 비슷한 과거 요청 실적 |
| ![인프라 영향](docs/screenshots/thumbs/15-infra-impact.png) | ![작업 일정](docs/screenshots/thumbs/16-infra-schedule.png) |
| **인프라·보안 영향** — 서버별 작업 방식(한 대씩·대기 서버 전환·중단), 서비스 중단 시간 | **작업 일정** — 위원회·점검 시간·변경 동결 반영, 희망일 대비 막대 일정표 |
| ![CR 접수](docs/screenshots/thumbs/10b-intake-freetext.png) | ![분석 규칙](docs/screenshots/thumbs/09-harness-guide.png) |
| **CR 접수** — 그냥 적으면 요청서 초안 + Claude 붙여넣기 문구 | **분석 규칙**(개발자 메뉴) — 단계마다 리플이 자동 검사하는 것 |

<sub>스크린샷은 화면 테스트가 자동으로 찍는다 → [화면 테스트 결과](docs/ui-test/ui-test-report.md) · [전체 스크린샷](docs/screenshots/)</sub>

## 산출물

| 산출물 | 보기 |
|---|---|
| 📄 **고객 보고서 PDF** (승인된 확정본 샘플) | [CR-001 고객 보고서.pdf](docs/samples/CR-001-고객보고서.pdf) — KPI·차트·영향 범위·무상유상·위험도·공수·금액·확인 요청·승인란 |
| 📑 **영향도 분석서** (자동 생성 샘플) | [CR-001 VIP 등급 신설](docs/samples/CR-001-영향도분석서.md) · [CR-005 카카오페이 결제 추가](docs/samples/CR-005-영향도분석서.md) · [CR-009 회원 목록 엑셀 다운로드](docs/samples/CR-009-영향도분석서.md) · **인프라** [CR-016 톰캣 취약점 긴급 조치](docs/samples/CR-016-영향도분석서.md) · [CR-019 MySQL 8.0 업그레이드](docs/samples/CR-019-영향도분석서.md) |
| 🖥️ **대시보드** | `java -jar ripple-core/target/ripple.jar dashboard` → http://localhost:8787 · [화면 안내](docs/dashboard.md) |
| 📚 **현장 문서** | [docs/documents.md](docs/documents.md) — 인터페이스 정의서·배치 목록·CR 관리대장·타임시트, 설계·장애 이력·보안 점검·취약점 공지·절차·SLA·단가표 (모두 가상) |
| 🏗️ **인프라·보안 분석** | [docs/infra.md](docs/infra.md) — 가상 운영 환경([sample-infra](sample-infra/)), 후보·게이트·서비스 중단·비용·일정 규칙 |
| ✅ **화면 테스트 결과** | [43개 시나리오 보고서](docs/ui-test/ui-test-report.md) — webapp-testing 스킬 + Playwright |
| 🧩 **스킬셋 2종** | [ripple-cr-analysis](skills/ripple-cr-analysis/SKILL.md) (스펙에서 자동 생성) · [webapp-testing](skills/webapp-testing/SKILL.md) (화면 테스트) → [설명](docs/skills.md) |
| 📐 **설계·하네스 상세** | [인프라·보안](docs/infra.md) · [설계 요약](docs/design.md) · [하네스·게이트·지표](docs/harness.md) · [지식 검색(RAG)](docs/knowledge-rag.md) · [채팅 모드](docs/chat-mode.md) |

## 빠른 시작

```bash
# 1) 빌드 (JDK 17+, Maven) — 화면까지 jar 하나에 들어간다 (Node 불필요)
cd ripple-core && mvn package && cd ..

# 2) 전체 검증 — "검증 통과" 와 지표 출력
java -jar ripple-core/target/ripple.jar verify --root .

# 3) 대시보드 — http://localhost:8787 (Windows: scripts\dashboard.bat)
java -jar ripple-core/target/ripple.jar dashboard

# 4) 정답셋 재생 → work/reports/ 에 영향도 분석서
java -jar ripple-core/target/ripple.jar replay CR-001

# 5) 채팅 모드 (API 키 없이): .mcp.json.example → .mcp.json 복사 후 Claude 에게 그냥 말하기
#    "골드 위에 VIP 등급 하나 더 생길 건데 어디 바뀌는지 찾아줘"  (CR 번호가 있으면 "CR-003 영향도 분석해줘")
```

<sub>Windows 에서 한글이 깨지면 `chcp 65001` 후 `java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar ...`</sub>

| 실행 모드 | 진입점 | 필요 조건 |
|---|---|---|
| 채팅 | `ripple.jar mcp` (MCP stdio 서버) | Claude 데스크톱 / Claude Code — **API 키 불필요** |
| API | `ripple.jar api CR-001` | 환경변수 `ANTHROPIC_API_KEY` |
| 대시보드 | `ripple.jar dashboard` | JDK 17+ |
| CLI | `verify` · `replay` · `validate-cr` · `knowledge` · `export-skill` | JDK 17+ |

모든 모드가 같은 정의 원본(`ripple-spec/`)·같은 엔진·같은 도구 구현을 쓰고, 세션마다 **스펙 지문(specHash)** 을 남겨 같은 스펙으로 동작했음을 증명한다.

## 설계 원칙

- **LLM 은 판단만** — 변경 의도 해석, 영향 대상 선택, 범위 판정, 개선 의견
- **사용자는 프롬프트를 쓰지 않는다** — 자유 문장 → 요청서 초안, 단계 지시문은 하네스가 이번 CR 맥락으로 조립(결정론, 세션에 기록)
- **하네스가 강제** — 단계 순서, 제출 형식, 대상 실존, 근거 `파일:줄` 유효성, 필수 후보 커버리지, 기준선 원문 일치
- **숫자는 규칙으로** — 위험도 8요인, 소요 단위 MD, 역할 배분. 단가·금액은 비워 두고 사람이 확정
- **근거 수준을 올려 잡지 않는다** — L3 그래프 확인 / L2 줄 인용 / L1 주장 / NEW 신규 / PRECEDENT 과거 사례
- **모르면 `[확인 필요]`** — 빈칸은 정합성 점검이 세어 분석서에 표시
- **전부 기록** — `decisions.tsv`(append-only), 분석 저널, 지표 → 재생·감사 가능

<details>
<summary><b>폴더 구조</b></summary>

```
ripple/
├─ ripple-spec/                단일 정의 원본 (manifest 지문으로 무결성 확인)
│  ├─ workflow.yaml · tools.yaml · taxonomy.yaml · cr-template.yaml · project.yaml · api.yaml
│  ├─ knowledge-schema.yaml    지식 문서 메타데이터 규칙 (LLM·하네스·사람이 채울 칸)
│  ├─ schemas/ prompts/ rules/ 제출 형식, 지시문, 위험도·소요·일정 규칙
│  └─ manifest.yaml            파일 sha256 + specHash (자동 생성)
├─ ripple-core/                Java 17 — 엔진·게이트·정적 분석 그래프·하네스·MCP·API·대시보드 서버·BM25 검색
├─ ripple-web/                 대시보드 화면 (React + TypeScript + Vite) → 빌드 결과는 jar 에 포함
│  └─ ui-test/                 화면 테스트 시나리오 (Playwright)
├─ skills/webapp-testing/      화면 테스트 스킬 (Anthropic 공개 스킬, Apache-2.0)
├─ skills/ripple-cr-analysis/  리플 분석 스킬 (export-skill 로 생성, 손 편집 금지)
├─ knowledge/                  지식 검색 대상 — 과거 CR·용어·회의록·계약·SLA·단가·설계·장애·보안·절차 (가상)
├─ sample-project/             가상 "회원·주문 관리" (Spring Boot + MyBatis + Thymeleaf + H2)
├─ sample-infra/               가상 운영 환경 — 구성 목록(서버·구성요소·방화벽·점검 시간) + 설정 파일
├─ sample-artifacts/           요구사항 기준선(비기능 포함) · 화면설계서 · 프로그램목록 · 테이블정의서 · TC · RTM
│                              · 인터페이스 정의서 · 배치 목록 · CR 관리대장 · 타임시트 (xlsx)
├─ cr/                         입력 양식 · 가상 CR 20건(앱 15 + 인프라·보안 5) · 정답셋 · INTENT 가정치
├─ docs/                       설계·하네스·대시보드·RAG·스킬 문서, 분석서 샘플, 화면 테스트 결과, 스크린샷
├─ scripts/                    데이터 생성, 대시보드·화면 테스트·커밋 실행 파일
└─ work/                       실행 결과 (git 제외)
```

</details>

<details>
<summary><b>일정</b></summary>

| 주차 | 내용 | 상태 |
|---|---|---|
| 1주차 | 샘플 프로젝트·가상 산출물·가상 CR 15건·정답셋, 하네스 골격, 채팅 모드(MCP) | ✅ |
| 2주차 | 정적 분석 그래프, 필수 후보·근거 유효 게이트, 정합성 점검, 근거 수준, 결정 기록·저널·스킬 생성, 대시보드, 화면 테스트 | ✅ |
| 3주차 | 지식 검색(RAG) — 유사 과거 CR·용어집, 실제 LLM 으로 15건 채팅 모드 실측, 산출물 매핑 정교화, 위험도 규칙 보정 | 진행 중 |
| 4주차 | 문서 업로드 → LLM 초안 → 승인 흐름, API 모드 동등성 시험, 설치 없이 실행(jpackage), 발표 자료 | 예정 |

</details>

<details>
<summary><b>가상 데이터 원칙</b></summary>

- 시스템·산출물·CR·요청자·회원은 **모두 가상**이다. 고객사 실명·개인정보·대외비를 넣지 않는다.
- 더미 이메일은 `example.com`, 연락처는 `010-0000-xxxx` 형식의 가상 번호다.
- API 키는 **환경변수로만** 받고 파일에 저장하지 않는다.
- 샘플 프로젝트의 결함(재고 검증 누락, 쿠폰 재사용)과 하드코딩은 분석 실험을 위해 **의도적으로** 넣은 것이다.

</details>
