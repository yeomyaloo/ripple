<div align="center">

<img src="docs/assets/ripple-logo.svg" width="88" alt="Ripple 로고" />

# 리플 (Ripple)

**Change-request impact analysis where the AI judges and the harness verifies — same request, same result.**<br/>
**변경요청(CR) 한 장을 넣으면, 영향 범위·계약 범위·위험도·추가 소요·작업 일정이 담긴 영향도 분석서가 나온다.**
**앱 수정뿐 아니라 보안 취약점·인증서·방화벽·버전 업그레이드·서버 증설 같은 인프라 변경도 같은 흐름으로.**
**총액이 정해진 정액 사업이면, 돈 대신 빼서 맞출 기능까지.**

LLM 은 판단만 하고, 숫자·순서·검증은 하네스(코드)가 강제한다. 근거 없는 칸은 지어내지 않고 `[확인 필요]` 로 남긴다.
목표는 빠르게보다 **매번 같게** — 같은 요청을 몇 번 돌려도 같은 결과와 같은 근거가 나오게 한다.

![Java 17](https://img.shields.io/badge/Java-17-2f6fde?logo=openjdk&logoColor=white)
![React 18](https://img.shields.io/badge/React-18-2f6fde?logo=react&logoColor=white)
![Unit tests](https://img.shields.io/badge/unit%20tests-185%20passed-1f8a4c)
![UI tests](https://img.shields.io/badge/UI%20tests-66%2F66-1f8a4c?logo=playwright&logoColor=white)
![MCP](https://img.shields.io/badge/MCP-17%20tools-6b5bd2)
![No API key needed](https://img.shields.io/badge/API%20key-optional-555)
![Data](https://img.shields.io/badge/data-100%25%20synthetic-555)

<sub>사내 AI 업무혁신 콘테스트 출품작 · 모든 데이터는 가상 · Internal AI contest entry · all data synthetic</sub>

**[English](#english) · [한국어](#한국어)**

</div>

<br/>

![Ripple dashboard / 리플 대시보드 — 개요](docs/screenshots/00-hero-overview.png)

## English

### What Ripple does

When a customer asks "please change this", someone has to work out **what code and screens to touch, whether the work is inside the contract or billable, how risky it is, how many man-days it takes, and when it can go live**. Ripple produces that impact analysis from a change request (CR) — even a one- or two-sentence one. It covers application changes and infrastructure/security work (patches, certificates, firewall rules, version upgrades, scale-out), and for fixed-price projects it proposes which not-yet-started features could be traded off instead of charging more.

**The goal is consistency, not speed.** Whoever runs it, however many times, the same request should give the same conclusion with the same evidence, and nothing should be missed.

### Why not just ask an AI chat?

| AI chat alone | With Ripple |
|---|---|
| Answers change every time you ask | Ripple asks in a fixed order and format. Requests whose in-scope/billable decision changed between runs: **1 → 0**. Overlap of the "files to change" list across 3 runs: **0.74 → 0.89** |
| Makes up plausible evidence | Every answer is checked against the real source and documents; wrong ones are sent back with the reason. Evidence pointing to non-existent `file:line`: **5 → 0** |
| Guesses effort and dates | Risk, effort and release date are computed by Ripple's rules, not by the AI. Same targets, same numbers |
| Doesn't know your company | Searches ~100 internal documents (contracts, requirements, meeting notes, standards, past CRs, incidents) and quotes them verbatim with location. Only approved documents are used |

<sub>Measured with the same AI (Claude Sonnet) and the same documents: 5 CRs × 3 runs without Ripple vs. with Ripple, 30 runs total. Raw data in [docs/experiment/](docs/experiment/).</sub>

### How it works

The AI only **judges** — 4 of the 10 steps (intent, impact tracing, contract scope, improvement notes). Ripple runs the other 6: it enforces step order, checks every submission with 10 gates (format, target exists, `file:line` is real, required candidates covered, requirement quotes match the original word for word, NEW/CHANGE consistency), and computes risk (13 factors), effort, schedule and cross-checks. The AI reaches Ripple through MCP (17 tools), so the only way to submit an answer is through Ripple's checks. Swap the AI and the checks and numbers stay the same.

Unknowns are never invented — they stay as `[확인 필요]` (to be confirmed) and become questions for the customer. A person reviews, confirms effort, approves, and exports a customer report as PDF or Excel.

### Measured results — real AI, 30 runs

| Metric | Without Ripple | With Ripple |
|---|---|---|
| Missed files to change | 1 (recall 99.4%) | **0** (100%) |
| Precision of the list | 0.57 | **0.85** |
| List length | 15.3 | **9.3** (40% less to review) |
| Invalid `file:line` evidence | 5 | **0** |
| Same CR, 3 runs — list overlap | 0.74 | **0.89** |
| Contract-scope decision matched answer key | **13/15** | 9/15 ⚠️ → fixed: 6/6 on the missed CRs, 8/8 on 8 unseen CRs |
| Time per analysis | **44 s** | 99 s |

We report the weaknesses too. Ripple initially judged some NEW features as CHANGE; we found the cause (the AI contradicted its own earlier step), added a three-question boundary check, and re-measured on CRs not used to design the rule ([docs/experiment-scope.md](docs/experiment-scope.md)). It is about twice as slow because every step is checked. Also measured on real open-source code (Spring PetClinic, [docs/experiment-petclinic.md](docs/experiment-petclinic.md)) and in a blind test with new CRs ([docs/experiment-blind.md](docs/experiment-blind.md)).

### Seven ways to run it

| | Way | What you need |
|---|---|---|
| ① | Dashboard only — `scripts\dashboard.bat` (or the bundled `대시보드_실행.bat`), then "시연 데이터 채우기" (load demo data) | Nothing (Java is bundled in the package) |
| ② | Recorded real AI runs — "실제 AI 분석" menu: 17 runs incl. 2 live chat sessions, plus the with/without comparison | Nothing |
| ③ | Claude Code chat — `AI분석_시작.bat` opens the dashboard and Claude Code, already connected | Claude account (no API key) |
| ④ | Claude Code plugin — `Claude플러그인_설치.bat` installs the `ripple` folder as a plugin; then just say "리플로 CR-001 분석해 줘" | Claude account |
| ⑤ | Claude Desktop — `Claude데스크톱_연결.bat` adds Ripple to the app's MCP config (backup kept) | Claude Desktop |
| ⑥ | Fully automatic via API — `API분석_실행.bat` (key typed hidden, never stored) | Anthropic API key |
| ⑦ | As a library / CLI / MCP server from your own program — [examples/](examples/) | Java 17 |

In ③–⑥ the analysis shows up live on the dashboard (refreshes every 2 s): each step, each rejection, each fix.

**Copy-paste prompts for all of these: [PROMPTS.md](PROMPTS.md).** A 2-minute recording of a real analysis: [submission/실행검증/AI분석_시연영상.mp4](submission/실행검증/AI분석_시연영상.mp4).

### Quick start

Just cloned it? You only need Java 17 — a built jar is committed as `bin/ripple.jar`, so Maven and Node are optional:

```bash
git clone https://github.com/yeomyaloo/ripple.git && cd ripple
java -jar bin/ripple.jar verify --root .                      # full self-check -> "검증 통과" (passed)
java -jar bin/ripple.jar dashboard                            # http://127.0.0.1:8787
```

Building from source (needed only after changing code):

```bash
cd ripple-core && mvn package && cd ..                       # JDK 17 + Maven; the UI is bundled into the jar
java -jar ripple-core/target/ripple.jar verify --root .       # full self-check -> "검증 통과" (passed)
java -jar ripple-core/target/ripple.jar dashboard             # http://127.0.0.1:8787
java -jar ripple-core/target/ripple.jar mcp --root .          # MCP server for Claude Code / Claude Desktop
java -jar ripple-core/target/ripple.jar api "Show phone numbers in the member list"   # needs ANTHROPIC_API_KEY
```

Runs entirely on one PC — no server, no database, no login. The dashboard listens on 127.0.0.1 only. Text sent to the AI has resident numbers, e-mails, phone numbers and configured names masked.

**All data in this repository is synthetic** (a fictional "member & order management" system, 20 fictional CRs, fictional contracts and documents). Entry for an internal AI innovation contest by team CR먹히조. The UI and documents are in Korean.

### What's new — 0.3 to 0.6.16

Ripple started as a CR impact analyzer (0.2). It now also covers the documents a change request produces.

- **0.3 — deliverables.** Requirements, design, test scenario, unit/integration test report (real screen tests with captured evidence) and cutover plan, filled into your company's Word/Excel templates. Dashboard tabs by project stage, a test tab, and project switching.
- **0.4 — linked update.** When a requirement changes and the CR is re-analyzed, `relink` shows what became stale and carries over only what is still valid (test results are never carried over). Plan first, apply by scope.
- **0.5 — plugin.** This repository is a Claude Code plugin: `/plugin marketplace add yeomyaloo/ripple` then `/plugin install ripple@ripple` installs the MCP server and skills. It analyzes the project you have open; no API key needed. The API mode is still available.
- **0.6 — the rest of the documents.** Ten more deliverables (traceability matrix, program change list, code review report, deployment request, data migration report, go-live report, manual changes, completion and interim reports, issue/risk register) built only from the analysis, uploaded designs and validated test records. Excel templates are now filled in place like Word templates. New projects can be created from the dashboard or `ripple init`.
- **0.6.16 — the dashboard explains wrong input.** Unknown addresses show a "no such screen" notice instead of a blank page; a missing analysis says so with a way back; an inbox with nothing analysed yet says how to start. Malformed JSON and non-Office files now get a 400 with a plain sentence instead of a 500 with library text. A file that is `.docx`/`.xlsx` in name only is refused as a template.
- **0.6.15 — command line says what to do.** New `sessions` command lists analyses (the id other commands need). No command prints a Java stack trace any more: missing arguments, a non-numeric `--port`, an empty search all give one line with the usage. Usage texts list the real deliverable types.
- **0.6.14 — long-running and command-line rough edges.** The chat (MCP) server re-reads settings when rates or baseline files change elsewhere (no restart). `tool` exits 1 on an error result. `validate-cr` says how many fields of a draft are still `[확인 필요]` instead of a bare "passed". A PDF timeout kills the browser's child processes too. The screen-test runner no longer double-starts, says so when Node.js is missing on Windows, and no longer garbles CP949 console output.
- **0.6.13 — API mode stops wasting tokens.** Prompt caching: the tool definitions + system prompt and the conversation so far are marked as cache points, so every response after the first re-reads them at the cached rate instead of full price. `temperature` is no longer sent (current models reject non-default values with a 400, which made API mode fail on the default model); an old config that still has it is retried without it. Answers cut off by the length limit are no longer executed — the turn is re-requested once with a doubled limit (default raised 4096 → 16000). Tool results are sent without indentation. Cache reads/writes and the stop reason are recorded per run. Not verified against the live API (no key used) — checked with a fake API server.
- **0.6.12 — saving no longer damages data.** Files are written to a temporary file and swapped in, so a crash or a concurrent reader never sees a half-written session. An unreadable session file is reported on the inbox instead of silently disappearing. Saving rates checks the edited YAML before writing anything (it must parse, untouched sections must stay identical, edited sections must read back as intended) and rolls back if a later step fails. Re-uploading a baseline file builds the new one before the old one is moved. Read-merge-write stores (design, test evidence, template registry) take a lock shared across processes.
- **0.6.11 — a new project no longer inherits the sample.** `init` used to copy the sample project's settings as they were, so a new project's prompts cited the sample's requirement IDs and contract clause, its rate card pointed at the sample's contract file with the sample's unit prices, and `project.yaml` named a common-code table that was never found. Those are now neutral or left empty. `verify` runs to the end without a gold set instead of crashing. Schedules mark the approval meeting, release window and team size as assumptions (`[확인 필요]`) when the project has not registered them. Values compared only as strings (`"GOLD".equals(...)`, select options) are recognized as a value set, so the places listing them become required candidates. `.xlsx` files without row numbers are read. User mistakes print one line instead of a Java stack trace.
- **0.6.10 — the dashboard only answers its own screen.** Every request now passes one gate: a non-local `Host` is refused (blocks DNS rebinding), `/api` refuses requests another site's page sent (`Origin`, `Sec-Fetch-Site`), and every write needs the `X-Ripple` header only the dashboard's own page can add. Before this, only five write routes were guarded — another web page open in the same browser could replace baseline files, start analyses (including the paid API mode), switch projects or forge approvals. Session ids that leave the sessions folder are rejected, and a report is read only from `reports/<session id>.md`.
- **0.6.9 — Hangul (.hwpx) and PDF export.** Deliverable drafts now download as `.hwpx` (written directly as OWPML, no libraries; text and tables only) and PDF (landscape A4, printed through the local Edge/Chrome like the client report). Not verified: opening the `.hwpx` in Hancom Office — it was not installed on the build machine.
- **0.6.8 — rates and effort units from the dashboard.** A new "단가·공수 기준" page edits the contract rate reference, per-item effort ranges, artifact/regression units, management buffer and role split. Any invalid value rejects the whole save with reasons; a save keeps the previous files, bumps the spec hash and applies to new analyses only.
- **0.6.7 — linked update recognizes the same program.** When two analyses name the same place differently — a program ID in one, its file path in the other, or the same path with backslashes or `./` — `relink` treats them as one item instead of "removed + added", and carries the design over under the new name. Program IDs also attach when the program list writes paths with backslashes.
- **0.6.6 — design and test runs from the dashboard.** Write the design ("how to change it") per impacted item in the session's deliverables tab, with the same reject-all checks as the CLI. In the test tab: create the Playwright kit, edit the script, install, and run it against a running app — results appear in the tab. Ripple only runs fixed commands; pass/fail comes from the script's own assertions.
- **0.6.5 — UI test caught up.** The browser test now covers the screens added since 0.3 (deliverables, tests, baseline documents, project switcher, real AI runs): 58 scenarios, all passing, screenshots regenerated. It found and fixed a mobile overflow on the baseline screen.
- **0.6.4 — chat flow, checked end to end.** A fresh AI given only the plugin's own guidance took one sentence from a user to a finished report over the real MCP protocol. The first run was rejected once on a field the instructions never named; after fixing the instructions and tools the second run finished with no rejection. `ripple_get_screen` now follows the form's POST to the controller, service implementation and JPA tables; code search reports when it was cut off.
- **0.6.3 — Excel templates, properly.** Inserting rows now adjusts formulas (including references from other sheets), conditional formatting, data validation, chart ranges, print areas and Excel tables, the way inserting rows in Excel does; computed columns are filled down; two-row (merged) headers are matched.
- **0.6.1 — JPA projects.** Impact candidates no longer depend on MyBatis mappers. Ripple follows one input field along its path — form input → controller method that receives it (and whether it is `@Valid`) → DTO field and its current validation — and marks that path as required candidates. Tables are read from `@Entity` classes when there is no DDL file. Candidates are ranked by relevance.
- **0.6.2 — baseline documents from the UI.** The six baseline spreadsheets (requirements, screens, programs, tables, test cases, traceability) can be uploaded from the dashboard or `ripple baseline add`. Columns are matched by header name, not position; a file missing a required column is rejected with what was missing. Paths and IDs are cross-checked against the source.

Details are in the Korean section below (버전 기록).

<br/>

---

<br/>
## 한국어

### 한눈에

| 지금은 | 리플을 쓰면 |
|---|---|
| CR 양식을 채우고 AI 에게 줄 프롬프트를 고민해야 한다 | **그냥 한두 문장으로 말하면** 요청서 초안을 만들고, 단계마다 이번 CR 에 맞는 지시문(후보·기준선 원문·과거 회고)을 **하네스가 자동 조립**한다 |
| 담당자가 소스·SQL·화면·테이블·공통코드를 **일일이 뒤져** 영향 범위를 잡는다 | 정적 분석 그래프가 후보를 뽑고, **빠뜨리면 하네스가 거부**한다 (`파일:줄` 근거 필수) |
| "범위 내냐 유상이냐"가 **말싸움**이 된다 | 요구사항 기준선 **원문을 인용**해 판정하고, 인용이 원문과 다르면 거부한다 |
| 공수가 사람마다 다르다 | 13개 요인 위험도·단위 MD 표로 **같은 CR 이면 같은 숫자** (단가·금액은 사람이 확정) |
| 보안 패치·DB 업그레이드는 "인프라 일"이라 영향 분석 없이 들어간다 | **운영 환경 구성 목록**(서버·구성요소·방화벽)에서 작업할 서버를 빠짐없이 뽑고, 이중화 정보로 **서비스 중단 여부·시간**, 앱 재빌드 필요 여부를 계산한다 |
| 계약서·요구사항 정의서를 받아도 PDF·워드·엑셀·한글로 흩어져 있어 근거로 못 쓴다 | **받은 형식 그대로 올리면** 글을 뽑아 지식 검색에 넣는다 — 2단 편집·머리말·꼬리말·쪽번호·표·암호·스캔본까지 가려 읽고, 근거에 **"계약서.pdf 3쪽"** 처럼 원본 위치를 붙인다. 담당자가 승인한 것만 쓴다 |
| 인터페이스 정의서·장애 이력·보안 공지를 따로 뒤진다 | 인터페이스·배치·**과거 장애**·**취약점 공지**·절차서를 영향 범위와 **ID 로 겹쳐** 자동으로 붙인다 (예: 결제 변경 → PG 연계 시험 + 결제 지연 장애의 재발 방지, CVE → 운영 설치 버전이 영향 범위인지) |
| "언제 끝나요?"에 답이 없다 | 역할별 공수 ÷ 인원, **변경관리위원회·정기 점검 시간·변경 동결**까지 반영해 **운영 반영 예정일**을 내고 희망일과 비교한다 (보안 긴급은 평일 야간) |
| 비슷한 일을 예전에 얼마나 들였는지 아무도 기억 못 한다 | 과거 CR 실적·회고를 **하네스가 자동으로 찾아 소요 옆에 병기**하고, 차이가 크면 경고한다 |
| 정액 사업에 추가 요청이 오면 무엇을 뺄지 감으로 정한다 | 필수가 아니고 아직 착수하지 않았으며 **이번 요청과 다른 업무 영역**인 기능만, 우선순위 낮은 것부터 담아 **빼서 맞출 조정안**을 규칙으로 계산한다 (기본값 — SI 사업 대부분이 정액이라서. 유지보수 유상 협의는 `contract.type: CHANGE_ORDER`) |
| 고객에게 줄 보고서를 따로 만든다 | 담당자가 검토·승인하면 **KPI 화면이 들어간 PDF·엑셀**이 버튼 한 번에 나온다 |
| 판단 과정이 남지 않는다 | 모든 제출·거부·계산을 **결정 기록·분석 저널**로 남기고, 화면에서 다시 본다 |

### 숫자로 보면

<table>
<tr>
<td align="center"><h2>0.74 → 0.89</h2>같은 요청 반복 일치도<br/><sub>실제 AI 30회 실측 — 흔들림 감소</sub></td>
<td align="center"><h2>5 → 0</h2>없는 줄을 가리킨 근거<br/><sub>232개 중 5개 → 140개 중 0개</sub></td>
<td align="center"><h2>0.99</h2>후보 재현율 (앱+인프라)<br/><sub>정답 수정 대상 89곳 중 88곳</sub></td>
<td align="center"><h2>66/66</h2>화면 테스트 통과<br/><sub>데스크톱·모바일·다크</sub></td>
</tr>
</table>

<sub>앞의 두 숫자는 실제 AI 실측(아래), 뒤의 두 숫자는 가상 "회원·주문 관리" 시스템과 가상 CR 20건(앱 15 + 인프라·보안 5)·정답셋 기준 (`ripple verify`). 품질 지표 화면에서 실측 원본으로 다시 계산해 보여 준다. 상세: [docs/harness.md](docs/harness.md#지표-ripple-verify-결과)</sub>

### AI 혼자 vs 리플 — 실제 AI 30회 실측

같은 AI(Claude Sonnet)에게 같은 문서와 같은 CR 을 주고, **리플 없이** 문서를 직접 뒤지게 한 경우와 **리플 도구로** 분석하게 한 경우를 비교했다. CR 5건 × 3회씩, AI 는 정답을 보지 않았다.

| 항목 | 리플 없음 | 리플 있음 |
|---|---|---|
| 고칠 곳 놓침 | 1곳 (재현율 99.4%) | **0곳** (100%) |
| 정밀도 — 찾은 것 중 정답 | 0.57 | **0.85** |
| 결과 목록 길이 | 15.3개 | **9.3개** (검토할 군더더기 −40%) |
| 근거 `파일:줄` 오류 | 5건 | **0건** (3회 돌려보내 고치게 함) |
| 같은 CR 3회 결과 일치도 | 0.74 | **0.89** |
| 연계·장애·보안 공지·절차 대조 일치도 (같은지만 봄, 정확도 아님) | 0.81 | **0.99** |
| 범위 판정 정답 일치 | **13/15** | 9/15 ⚠️ → 보강 후 이전에 틀린 CR 6/6 |
| 걸린 시간 | **44초** | 99초 |

- **리플의 차이는 평균 점수보다 "흔들림과 검증"에서 난다.** 군더더기가 줄고, 근거가 틀리지 않고, 누가 돌려도 같은 결과가 나온다.
- **놓침 차이는 작았다.** 샘플 프로젝트가 작아서(소스 83개) 강한 AI 는 혼자서도 거의 다 찾는다.
- **실제 코드로도 쟀다.** 공개 오픈소스 Spring PetClinic(실제 소스·SQL·테스트)에 CR 3건 × 3회 × 2방식 = 18회. 처음엔 리플이 다국어 메시지·DB별 SQL 을 놓쳐 졌고(재현율 0.52), 후보 규칙을 보강해 다시 잰 결과 **일치도 0.71 → 0.92 · 근거 오류 9 → 0 · 재현율 0.73 → 0.98** → [docs/experiment-petclinic.md](docs/experiment-petclinic.md)
- **처음 보는 CR 로 블라인드 검증도 했다.** 리플을 고친 뒤 새로 만든 CR 5건(정답 먼저 확정, 결과 보고 안 고침) 20회 → **일치도 0.69 → 0.86 · 근거 오류 8 → 0 · 재현율 0.64 → 0.79**. 드러난 약점(사유만 적으면 필수 후보를 뺄 수 있음)은 결과를 기록한 뒤 고쳐, 같은 5건 재현율 0.79 → 0.89 → [docs/experiment-blind.md](docs/experiment-blind.md)
- **약점도 드러났고, 고쳤다.** 신규(NEW)를 변경(CHANGE)으로 판정하는 쪽으로 기울었다. 원인은 AI 가 앞 단계에서 '새 외부 연계'라고 해 놓고 판정에서 뒤집은 것. 세 질문과 일관성 검사를 넣고 **규칙을 만들 때 보지 않은 새 CR 8건**으로 재니 기존 규칙 7/8 → 8/8, 이전에 틀린 CR 0/6 → 6/6 → [docs/experiment-scope.md](docs/experiment-scope.md). 시간은 2배 걸린다.

<sub>방법·CR별 결과·한계·다시 재는 법: [docs/experiment.md](docs/experiment.md) · 원본 결과 30건: [docs/experiment/runs/](docs/experiment/runs/)</sub>

### 어떻게 동작하나

![리플 동작 흐름 — 10단계 하네스](docs/assets/ripple-flow.png)

<sub>AI 가 순서를 건너뛰거나 규칙을 어기면 리플이 이유와 함께 돌려보내고, AI 가 고쳐서 다시 냅니다.</sub>

### 구조

```mermaid
flowchart LR
  subgraph IN["들어오는 곳"]
    U["담당자<br/>한두 문장 · CR 양식"]
    AI["AI (Claude)<br/>판단만 한다"]
  end
  subgraph ENTRY["실행 모드 — 같은 도구 17종"]
    MCP["채팅 모드<br/>MCP 서버"]
    API["API 모드"]
    WEB["대시보드<br/>React 화면"]
    CLI["CLI<br/>verify · replay · tool"]
  end
  subgraph CORE["리플 엔진 (Java)"]
    ENG["상태 머신 10단계<br/>RippleEngine"]
    GATE["게이트 10종<br/>형식·실존·근거·필수 후보·원문 인용·신규/변경 경계"]
    PC["지시문 조립<br/>PromptComposer"]
    H["하네스 계산<br/>위험도·공수·일정·문서 대조·정합성 17종"]
    REP["분석서·고객 보고서<br/>PDF·엑셀"]
  end
  subgraph IDX["색인 — 시작할 때 한 번 만든다"]
    G["코드 그래프<br/>호출·SQL·화면"]
    A["산출물 색인<br/>요구사항·TC·인터페이스·배치·타임시트"]
    K["지식 검색 BM25<br/>과거 CR·계약·장애·보안 공지·절차<br/>+ 올린 PDF·워드·엑셀·한글"]
    I["운영 환경<br/>서버·구성요소·방화벽"]
  end
  subgraph DATA["원본 (전부 파일)"]
    SPEC["ripple-spec/<br/>단계·규칙·형식 — 단일 정의 원본"]
    SRC["sample-project · sample-artifacts<br/>knowledge · sample-infra"]
  end
  LOG["기록<br/>결정 기록 · 저널 · 지표 · 세션"]

  U --> WEB
  U --> MCP
  AI <--> MCP
  AI <--> API
  ENTRY --> ENG
  ENG --> GATE & PC & H
  H --> REP
  CORE --> IDX
  IDX --> SRC
  ENG -.규칙.-> SPEC
  ENG --> LOG
```

| 층 | 하는 일 | 주요 코드 |
|---|---|---|
| 실행 모드 | 채팅·API·대시보드·CLI 가 **같은 도구 구현**을 부른다. 모드가 달라도 결과가 같다 | `mcp/McpServer` · `api/ApiOrchestrator` · `web/DashboardServer` · `cli/Main` · `tools/RippleTools` |
| 엔진 | 단계 순서를 지키고, AI 제출을 게이트로 검사해 통과·거부한다 | `engine/RippleEngine` · `engine/Gates` · `engine/PromptComposer` |
| 하네스 계산 | AI 가 고른 대상으로 위험도·공수·일정·문서 대조·정합성을 **코드로** 계산한다 | `harness/*` (RiskCalculator · EffortCalculator · SchedulePlanner · ContextLinker · CoherenceChecker …) |
| 색인 | 소스·산출물·지식 문서·운영 환경을 읽어 후보와 근거를 만든다 | `graph/*` · `index/ArtifactIndex` · `knowledge/*` · `infra/*` |
| 문서 수집 | PDF·워드·엑셀·파워포인트·한글·CSV 를 **외부 라이브러리 없이** 읽어 지식 문서로 (2단·머리말·꼬리말·표·암호·스캔본 처리, 원본 위치) | `ingest/*` (PdfParser · OfficeParser · TextCleaner · Ingestor) |
| 원본 | 규칙과 데이터는 전부 파일이다. 규칙을 바꾸면 스펙 지문(specHash)이 바뀐다 | `ripple-spec/` · `sample-*/` · `knowledge/` |
| 기록 | 모든 제출·거부·계산을 남겨 다시 보고 감사할 수 있다 | `log/*` → `work/` |

<sub>AI 가 하는 일은 네 단계(의도 해석·영향 추적·범위 판정·개선 의견)의 **판단**뿐이다. 나머지 여섯 단계는 리플이 계산한다. 단계별 상세: [docs/harness.md](docs/harness.md) · [docs/design.md](docs/design.md)</sub>

### 화면

| | |
|---|---|
| ![고객 보고서](docs/screenshots/thumbs/12-client-report.png) | ![검토·승인](docs/screenshots/thumbs/07b-session-review.png) |
| **고객 보고서** — KPI·차트 + 본문, 버튼 한 번에 PDF·엑셀 (탭별 내려받기도) | **검토·승인** — 판정 수정(사유 필수)·확정 공수·단가 → 승인하면 '확정' 도장 |
| ![분석 상세](docs/screenshots/00-hero-session.png) | ![비용·일정](docs/screenshots/thumbs/04-session-risk-effort.png) |
| **분석 상세** — 결론 한 줄(비용·공수·반영일·위험도·고객 확인) + 확인할 것·주의할 것 | **비용·일정** — 위험 요인, 공수 내역, 비슷한 과거 요청 실적, 작업 일정 |
| ![인프라 영향](docs/screenshots/thumbs/15-infra-impact.png) | ![작업 일정](docs/screenshots/thumbs/16-infra-schedule.png) |
| **인프라·보안 영향** — 서버별 작업 방식(한 대씩·대기 서버 전환·중단), 서비스 중단 시간 | **작업 일정** — 위원회·점검 시간·변경 동결 반영, 희망일 대비 막대 일정표 |
| ![지식 문서 올리기](docs/screenshots/thumbs/18-knowledge-upload.png) | ![검색해 보기](docs/screenshots/19-knowledge-search.png) |
| **지식 문서** — PDF·워드·엑셀·파워포인트·한글을 올리면 읽기 상태, 못 읽으면 이유와 할 일 | **검색해 보기** — 원문 그대로 인용 + 원본 위치(파일·쪽) |
| ![새 변경 요청](docs/screenshots/thumbs/10b-intake-freetext.png) | ![분석 규칙](docs/screenshots/thumbs/09-harness-guide.png) |
| **새 변경 요청** — 그냥 적으면 요청서 초안 + Claude 붙여넣기 문구 | **분석 규칙**(개발자 메뉴) — 단계마다 리플이 자동 검사하는 것 |
| ![산출물](docs/screenshots/thumbs/23-session-deliverables.png) | ![기준 산출물](docs/screenshots/thumbs/25-baseline.png) |
| **산출물** — 받을 수 있는 것, 더 필요한 것, 못 만드는 것 | **기준 산출물** — 6종 현황과 소스 대조 |
| ![테스트](docs/screenshots/thumbs/24-session-tests.png) | ![프로젝트](docs/screenshots/26-project-box.png) |
| **테스트** — 시험 항목·기록·결과서 | **프로젝트** — 여러 프로젝트를 오가고 새로 만들기 |
| ![단가·공수 기준](docs/screenshots/thumbs/29-rules.png) | ![설계 적기](docs/screenshots/thumbs/28-design.png) |
| **단가·공수 기준** — 계약 단가·단위 공수·역할 배분을 화면에서 고침 | **설계 적기** — 고칠 곳마다 설계를 적어 분석설계서에 싣기 |

<sub>스크린샷은 화면 테스트가 자동으로 찍는다 → [화면 테스트 결과](docs/ui-test/ui-test-report.md) · [전체 스크린샷](docs/screenshots/)</sub>

### 산출물

| 산출물 | 보기 |
|---|---|
| 📄 **고객 보고서 PDF** (승인된 확정본 샘플) | [CR-001 고객 보고서.pdf](docs/samples/CR-001-고객보고서.pdf) — KPI·차트·영향 범위·무상유상·위험도·공수·금액·확인 요청·승인란 |
| 📑 **영향도 분석서** (자동 생성 샘플) | [CR-001 VIP 등급 신설](docs/samples/CR-001-영향도분석서.md) · [CR-005 카카오페이 결제 추가](docs/samples/CR-005-영향도분석서.md) · [CR-009 회원 목록 엑셀 다운로드](docs/samples/CR-009-영향도분석서.md) · **인프라** [CR-016 톰캣 취약점 긴급 조치](docs/samples/CR-016-영향도분석서.md) · [CR-019 MySQL 8.0 업그레이드](docs/samples/CR-019-영향도분석서.md) |
| 🖥️ **대시보드** | `java -jar ripple-core/target/ripple.jar dashboard` → http://localhost:8787 · [화면 안내](docs/dashboard.md) |
| 📥 **문서 수집** | [docs/knowledge-rag.md](docs/knowledge-rag.md#파일-수집--pdf워드엑셀파워포인트한글을-그대로-올린다) — 형식별 읽는 법, 읽기 어려운 경우 11가지 처리, 승인 흐름 · 시험 문서 17개 [sample-docs/](sample-docs/) |
| 📚 **현장 문서** | [docs/documents.md](docs/documents.md) — 인터페이스 정의서·배치 목록·CR 관리대장·타임시트, 설계·장애 이력·보안 점검·취약점 공지·절차·SLA·단가표 (모두 가상) |
| 🏗️ **인프라·보안 분석** | [docs/infra.md](docs/infra.md) — 가상 운영 환경([sample-infra](sample-infra/)), 후보·게이트·서비스 중단·비용·일정 규칙 |
| ✅ **화면 테스트 결과** | [60개 시나리오 보고서](docs/ui-test/ui-test-report.md) — webapp-testing 스킬 + Playwright |
| 🧩 **스킬셋 3종** | [ripple-cr-analysis](skills/ripple-cr-analysis/SKILL.md) (스펙에서 자동 생성) · [ripple-deliverables](skills/ripple-deliverables/SKILL.md) (산출물 만들기) · [webapp-testing](skills/webapp-testing/SKILL.md) (화면 테스트) → [설명](docs/skills.md) |
| 💼 **정액 사업 시나리오** | [scenarios/public-fixed/report.md](scenarios/public-fixed/report.md) — 대규모 정액 구축 사업을 참고한 가상 시나리오에 업무 영역·기능·요청을 넣어 범위 조정을 차례로 계산 (`ripple.jar scenario`) |
| 🔬 **실제 AI 실측** | [docs/experiment.md](docs/experiment.md) — 리플 없음 vs 있음 30회, CR별 결과, 드러난 약점, 다시 재는 법 |
| 📝 **프로젝트 산출물 초안** | [docs/deliverables.md](docs/deliverables.md) — 분석 결과에서 CR 요구사항 정의서·분석설계서·전환계획서·테스트 시나리오·테스트 결과서를 엑셀·워드·마크다운으로 (아래 [프로젝트 산출물 만들기](#프로젝트-산출물-만들기)), 실제 출력 [docs/samples/deliverables/](docs/samples/deliverables/) |
| ⚖️ **신규/변경 판정 보강** | [docs/experiment-scope.md](docs/experiment-scope.md) — 틀린 원인, 세 질문 규칙, 규칙 설계에 쓰지 않은 새 CR 8건으로 기존 규칙과 비교 (`scenarios/scope-heldout/`) |
| 🙈 **블라인드 검증** | [docs/experiment-blind.md](docs/experiment-blind.md) — 리플을 고친 뒤 새로 만든 CR 5건, 정답 먼저 확정(지문), 결과 보고 안 고침. 약점·정답 오류도 기록 |
| 🐾 **실제 코드 실측** | [docs/experiment-petclinic.md](docs/experiment-petclinic.md) — 공개 오픈소스 PetClinic 18회, 리플이 처음 진 이유와 고친 뒤 결과 (`scripts/gen_realdata_petclinic.py`로 다시 만들 수 있음) |
| 🛠️ **개발 흐름** | [docs/dev-flow.md](docs/dev-flow.md) — 사람이 요청·결정하고 Claude가 설계·구현·검증하는 실제 흐름, 검증 방법, 실제 사례, 지켜 온 규칙 · 그림 [dev-flow.png](docs/assets/dev-flow.png) |
| 📐 **설계·하네스 상세** | [인프라·보안](docs/infra.md) · [설계 요약](docs/design.md) · [하네스·게이트·지표](docs/harness.md) · [지식 검색(RAG)](docs/knowledge-rag.md) · [채팅 모드](docs/chat-mode.md) |

### 쓰는 방법 7가지

| | 방법 | 필요한 것 |
|---|---|---|
| ① | 화면만 보기 — `scripts\dashboard.bat` (실행검증 압축에서는 `대시보드_실행.bat`) → '시연 데이터 채우기' | 없음 |
| ② | AI가 실제로 한 일 — 화면 '실제 AI 분석': 기록 17건(채팅 실시간 2건 포함)과 리플 있고 없고 비교 | 없음 |
| ③ | Claude Code 채팅 — `AI분석_시작.bat` | Claude 계정 (API 키 불필요) |
| ④ | Claude Code 플러그인 — `Claude플러그인_설치.bat` | Claude 계정 |
| ⑤ | Claude 데스크톱 앱 — `Claude데스크톱_연결.bat` | Claude 데스크톱 앱 |
| ⑥ | API 자동 분석 — `API분석_실행.bat` | Claude API 키 |
| ⑦ | 내 프로그램에서 — 라이브러리·명령줄·MCP 서버 ([examples/](examples/)) | Java 17 |

bat 파일과 그림 안내는 [submission/실행검증/](submission/실행검증/)에 있습니다. **채팅에 붙여 넣을 문장은 [PROMPTS.md](PROMPTS.md)**, AI가 분석하는 2분 영상은 [AI분석_시연영상.mp4](submission/실행검증/AI분석_시연영상.mp4).

### 버전 기록

#### 0.6.16 — 화면이 잘못 쓴 것을 설명한다

대시보드를 띄워 주소를 틀리게 넣고, 빈 값·깨진 파일·이상한 값을 보내 보며 찾은 것들이다.

| 무엇이 | 전에는 | 이제는 |
|---|---|---|
| 없는 메뉴 주소 (`#/아무거나`) | 본문이 빈 화면 | "없는 화면입니다 — 요청함에서 시작하세요" |
| 없는 분석 주소 | "**오류** 없는 세션: CR-…" ('오류 없는 세션'으로 읽힘) | "이 분석을 찾을 수 없습니다 — 지워졌거나 지금 프로젝트의 분석이 아닙니다" + 요청함으로 돌아가기 |
| 분석이 하나도 없는 요청함 | "이 조건에 맞는 요청이 없습니다" (옆에는 '전체 20') | "아직 분석한 요청이 없습니다. 새 변경 요청으로 시작하세요 — 받아 둔 요청서 20건은 '전체'에 있습니다" |
| 그 밖의 오류 문구 | "**오류** …" | "**문제가 생겼습니다** — …" |
| 깨진 JSON 을 보냄 | 500 + 라이브러리 영어 문구(`JsonEOFException … Source: REDACTED …`) | 400 "보낸 내용을 읽지 못했습니다 — JSON 형식이 아닙니다 (1번째 줄 12번째 글자 근처)" |
| 엑셀이 아닌 파일을 요청서로 올림 | 500 `UncheckedIOException: ZipException …` | 400 "파일을 열지 못했습니다 — 엑셀·워드 파일이 아니거나 손상됐습니다" |
| 엑셀이 아닌 파일을 기준 산출물로 올림 | 400 이지만 문구에 `java.util.zip.ZipException` | "엑셀(.xlsx) 파일이 아니거나 손상됐습니다. 엑셀에서 다시 저장해 올려 주세요" |
| 이름만 `.docx` 인 파일을 템플릿으로 올림 | 받아들여 "어느 산출물인지 골라 주세요" 목록을 보여 줌 | "이름은 .docx 이지만 속은 워드 파일이 아닙니다" 로 받지 않음. 내용이 없는 파일도 받지 않음 |
| 리플 안의 뜻밖의 문제 | `클래스이름: 메시지` | "리플 안에서 문제가 생겼습니다 (…) — 되풀이되면 대시보드를 다시 켜 보세요" |

멀쩡했던 것(고치지 않음): 빈 요청은 단추가 눌리지 않고, 단가에 글자·음수를 넣으면 칸 이름과 이유를 대며 아무것도 저장하지 않고, 검토의 이상한 상태·음수 공수, 모르는 산출물 종류·형식, 없는 프로젝트 폴더는 모두 이유를 말하며 거부했다.

확인한 것: 테스트 185건 통과(1건 추가 — 잘못 보낸 다섯 가지가 모두 400 이고 문구에 자바 오류 이름이 없음), `verify` 통과, 화면 테스트 66/66(없는 분석·없는 화면 주소 1건 추가). 고친 화면 세 곳은 브라우저로 직접 봤다.

**하지 않은 것**
- 분석 상세의 탭 안쪽(설계 올리기·시험 실행·검토 입력)은 서버 응답만 찔러 봤고, 화면에서 하나하나 틀리게 눌러 보지는 않았다.
- 좁은 화면(휴대폰)에서의 틀린 입력은 따로 보지 않았다 (기존 화면 테스트의 모바일 점검은 통과).

#### 0.6.15 — 명령줄이 무엇을 하면 되는지 말한다

직접 명령을 하나씩 틀리게 쳐 보고 찾은 것들이다.

| 무엇이 | 전에는 | 이제는 |
|---|---|---|
| 분석 번호 찾기 | 명령 8개가 분석 번호를 받는데 번호를 볼 명령이 없음 (화면을 열거나 폴더를 뒤져야 함) | `ripple sessions` — 분석 번호·상태(완료/진행 중인 단계)·방식·요청 제목. 읽지 못한 분석 파일도 알린다 |
| `candidates` 를 값 없이 | 자바 오류 덩어리(`IndexOutOfBoundsException …`) | 사용법 한 줄 |
| 그 밖의 뜻밖의 실패 | 일부 종류만 한 줄로 바꾸고 나머지는 오류 덩어리 | 모두 한 줄. 자세한 기록은 `RIPPLE_DEBUG=1` |
| `dashboard --port abc` | `For input string: "abc"` | "--port 에는 숫자를 줍니다 (예: --port 9000)" |
| `knowledge search` 를 말 없이 | 아무것도 안 나오고 성공으로 끝남 | 사용법. 찾은 것이 없으면 없다고 말한다 |
| 없는 분석 번호 | "없는 세션: …" | 뒤에 "분석 번호는 `ripple sessions` 로 봅니다" |
| `deliverable`·`layout-from` 사용법 | 산출물 종류를 3가지만 적음 | 실제 15종을 그대로 보여 준다 |
| 도움말 | `init`·`manifest` 줄이 어긋나 있고 산출물 14종이라 적힘 | 줄 맞춤, 15종, `sessions` 추가 |

확인한 것: 테스트 184건 통과(1건 추가), `verify` 통과, 화면 테스트 65/65. 위 경우를 명령줄에서 하나씩 쳐서 문구를 직접 봤다.

#### 0.6.14 — 오래 떠 있을 때와 명령줄의 자잘한 문제

| 무엇이 | 전에는 | 이제는 |
|---|---|---|
| 채팅 서버와 대시보드 | 채팅 서버는 시작할 때 읽은 설정으로 계속 돎 — 대시보드에서 단가·기준 산출물을 바꿔도 Claude 를 다시 시작해야 반영 | 도구를 부를 때마다 설정 폴더(`ripple-spec`)와 기준 산출물 6종이 바뀌었는지 보고, 바뀌었으면 다시 읽는다. 쓰는 도중이거나 깨진 설정이면 전 설정으로 계속하고 다음 호출 때 다시 본다 |
| `tool` 종료 값 | 없는 분석·없는 도구여도 0 | 결과에 `error` 가 있으면 1 (하네스의 거부는 정상 응답이라 0) |
| `validate-cr` 에 초안을 주면 | "양식 검증 통과" — 칸이 `[확인 필요]` 로 채워져 있어도 | "양식 검증 통과 — 단, 확인이 필요한 칸 4개: 요청 부서, 요청자, …" |
| PDF 만들기 시간 초과 | 브라우저 부모 프로세스만 끝냄 — 자식이 남아 임시 폴더를 붙잡음 | 자식까지 끝내고, 다시 해 볼 방법을 알려 준다 |
| 화면 시험 '준비'·'실행' 단추 | 거의 동시에 두 번 누르면 둘 다 돎 | 하나만 돈다 |
| 윈도우에 Node.js 가 없을 때 | 깨진 글자 한 줄만 나오고 무엇을 해야 하는지 없음 | "'npm' 을 찾지 못했습니다 — Node.js 를 깔고 리플을 다시 시작하세요" |
| 윈도우 명령창이 내는 한글 | UTF-8 로 읽어 깨짐 | UTF-8 이 아니면 그 PC 의 글자표(CP949)로 읽는다 |

확인한 것: 테스트 183건 통과(3건 추가 — 다른 곳에서 단가를 고친 뒤 채팅 쪽 설정 지문이 바뀜·깨진 설정이 끼면 전 설정 유지, 초안의 모르는 칸 4개, 글자표 판별), `verify` 통과, 화면 테스트 65/65. 명령줄에서 없는 분석을 불러 종료 값 1, 정상 호출 0, 초안 검증 문구를 직접 봤다.

**하지 않은 것**
- 채팅 서버는 대시보드에서 **다른 프로젝트로 바꾼 것**은 따라가지 않는다 (채팅 서버는 자기가 열린 폴더의 프로젝트를 본다).
- 지식 문서·운영 환경 목록이 바뀐 것은 이 다시 읽기의 대상이 아니다.
- PDF 시간 초과와 Node.js 없는 경우는 **실제로 일으켜 보지 못했다** (이 PC 에는 브라우저와 Node.js 가 있다). 코드와 단위 테스트로만 확인했다.

#### 0.6.13 — API 방식이 토큰을 헛쓰지 않는다

API 방식(`ripple api …`, 화면의 API 분석)만 바뀐다. 채팅 방식과 분석 결과는 그대로다.

| 무엇이 | 전에는 | 이제는 |
|---|---|---|
| 되풀이해 보내는 내용 | 응답마다 도구 정의 17종 + 고정 지시문 + 그때까지의 대화 전체를 **정가로** 다시 보냄. 응답이 20번이면 앞부분을 20번 값 치름 | **프롬프트 캐시**: 도구·지시문에 지점 하나, 대화 맨 끝에 지점 하나를 찍는다. 두 번째 응답부터 앞부분은 캐시 읽기 값(정가의 약 1/10)으로 읽히고 새로 붙은 부분만 정가다. 캐시에 처음 적을 때는 정가의 약 1.25배 |
| `temperature: 0` | 항상 보냄 — 지금 기본 모델(`claude-sonnet-5-5`)은 기본값이 아닌 값을 400 으로 거부하므로 **API 방식이 첫 요청에서 실패** | 보내지 않는다 (`api.yaml` 에서 뺌). 예전 설정이 남은 프로젝트는 거부되면 빼고 다시 보내고, 결과의 `notes` 에 알린다. 같은 결과는 온도가 아니라 리플의 검사가 맡는다 |
| 답 길이 한도 | 4096 토큰 — 영향 범위가 큰 제출은 도중에 잘리고, 잘린 채 멈춰 그때까지 쓴 토큰이 버려짐 | 16000. 그래도 잘리면 **잘린 답은 실행하지 않고** 한도를 두 배(최대 32000)로 올려 그 차례를 한 번 더 받는다. 또 잘리면 이유를 남기고 멈춘다 |
| 도구 결과 | 들여쓴 JSON (공백·줄바꿈도 토큰) | 들여쓰기 없는 JSON |
| 쓴 양 기록 | 입력·출력 토큰만 | 캐시 읽기·캐시 쓰기 토큰, 멈춘 이유(`stopReason`), 잘려서 다시 받은 횟수를 `work/api-runs.jsonl` 과 `ripple usage` 에 남긴다. `inputTokens` 는 정가로 낸 입력만이다 |
| 생각의 깊이 | 정할 수 없음 | `api.yaml` 에 `effort: medium` 처럼 적으면 보낸다. 기본은 적지 않음(모델 기본값) |

확인한 것: 테스트 180건 통과(4건 추가 — 잘린 답 재요청, 계속 잘리면 멈춤, temperature 거부 후 재요청, 캐시 사용량 집계. 기존 동등성 시험에 캐시 지점이 요청마다 정확히 2개이고 앞 대화가 글자 하나 바뀌지 않는지 추가), `verify` 통과, 화면 테스트 65/65.

**확인하지 못한 것**
- **실제 API 로는 돌려 보지 않았다** (키를 쓰지 않았다). 요청 모양은 가짜 API 서버로만 확인했다. 실제로 얼마가 줄었는지는 `work/api-runs.jsonl` 의 `cacheReadTokens` 로 재야 한다.
- 캐시는 5분 동안 쓰이지 않으면 사라진다. 한 번의 분석 안에서는 이어 쓰이지만, 분석과 분석 사이에는 도구·지시문 부분만(5분 안에 다시 돌릴 때) 이어 쓰인다.
- `effort` 를 낮추면 싸지지만 분석 품질이 달라질 수 있다. 기본값을 바꾸지 않았고, 재 보지 않았다.

#### 0.6.12 — 저장이 자료를 망가뜨리지 않는다

| 무엇이 | 전에는 | 이제는 |
|---|---|---|
| 분석·설정 파일 쓰기 | 있던 파일 위에 바로 씀 — 쓰는 도중 프로그램이 죽거나 다른 프로세스(대시보드 ↔ 채팅)가 읽으면 반쯤 쓴 파일 | 같은 폴더의 임시 파일에 다 쓴 뒤 이름을 바꿔치기. 보이는 것은 전 내용이거나 새 내용뿐 |
| 깨진 분석 파일 | 요청함에서 말없이 빠짐 (없는 분석과 구별 안 됨) | 요청함 맨 위에 "읽지 못한 분석 파일 N개"와 파일 이름·폴더를 알린다. 열려고 하면 "분석 파일이 깨져 읽지 못했습니다"라고 답한다. 파일은 지우지도 고치지도 않는다 |
| 단가·공수 기준 저장 | 고친 글을 바로 씀 — 손으로 고친 파일(구역 안의 빈 줄, 맨 왼쪽 주석, 들여쓰지 않은 목록)에서는 구역 끝을 잘못 찾아 옛 줄이 남거나 파일이 깨질 수 있었음 | 쓰기 전에 임시 폴더에서 실제로 읽어 본다: 읽히는지, 고치지 않는 구역이 그대로인지, 고친 구역이 적으려던 값 그대로인지. 하나라도 어긋나면 아무것도 쓰지 않고 이유를 돌려준다. 구역 끝도 빈 줄·주석·맨 왼쪽 목록 줄을 넘어 제대로 찾는다 |
| 단가 저장 도중 실패 | 단가 파일만 바뀌고 공수 파일·매니페스트는 그대로일 수 있었음 | 세 파일을 전 내용으로 되돌린다 |
| 단가 백업 | 같은 초에 두 번 저장하면 앞의 백업을 덮어씀 | 뒤에 `-2`, `-3` 을 붙여 따로 남긴다 |
| 기준 산출물 다시 올리기 | 옛 파일을 먼저 `이전/` 으로 옮긴 뒤 새 파일을 씀 — 쓰다 실패하면 자리가 빔 | 새 파일을 다 만든 뒤 옛 파일을 `이전/` 에 복사하고 바꿔치기 |
| 기준 산출물을 올린 뒤 | 대시보드가 `--work` 로 준 작업 폴더를 잊고 기본 폴더를 봄 | 같은 작업 폴더를 그대로 쓴다 |
| 설계·시험 기록·템플릿 목록 | 읽고-합치고-쓰는 사이에 다른 요청이 끼면 한쪽이 올린 것이 사라질 수 있었음 | 한 번에 하나씩 (같은 프로세스의 다른 요청, 다른 프로세스 모두). 잠금 파일은 프로젝트가 아니라 임시 폴더에 둔다 |
| 템플릿 목록(`deliverable-templates.yaml`) | 등록할 때마다 아는 네 항목만 남기고 다시 씀 — 손으로 적은 항목이 사라짐 | 다른 산출물의 줄은 손으로 적은 항목까지 그대로 둔다 |
| 화면에서 템플릿 올리기 | 등록부터 하고 채워 봄 — 채우다 실패해도 등록된 채 남음 | 채워 보는 데까지 통과한 뒤 등록 |
| 깨진 프로젝트 목록(`~/.ripple/projects.json`) | 말없이 버리고 새로 씀 | 덮어쓰기 전에 `projects.json.broken` 으로 남긴다 |

확인한 것: 테스트 176건 통과(7건 추가 — 큰 파일을 40번 고쳐 쓰는 동안 계속 읽어도 깨진 내용이 한 번도 안 보임, 빈 파일·잘린 파일을 화면 API 가 알림, 손으로 고친 단가 파일에서 고친 값만 바뀜, 안전하지 않은 글의 이유 5가지, 기준 산출물 다시 올리기, 템플릿 목록의 손으로 적은 항목, 8개 스레드가 200번 합쳐 써도 200건), `verify` 통과, 화면 테스트 65/65. 대시보드를 띄워 분석 폴더에 빈 파일을 두고 요청함에서 알림 문구를 직접 봤다.

**하지 않은 것**
- 단가 구역 안에 사람이 적은 **주석과 추가 항목은 저장할 때 사라진다** (구역을 통째로 다시 쓴다). 구역 밖의 주석은 그대로다.
- **채팅 서버는 대시보드에서 바꾼 단가·기준 산출물·프로젝트를 다시 시작해야 본다.** 분석(세션) 파일은 바뀌면 다시 읽지만 설정은 시작할 때 읽은 것을 쓴다.
- 분석 파일 하나를 **두 프로세스가 같은 순간에 고치면** 나중에 쓴 쪽 내용이 남는다 (파일이 깨지지는 않는다).
- 깨진 분석 파일을 **자동으로 복구하지 않는다** — 무엇이 맞는 내용인지 리플은 알 수 없다.

#### 0.6.11 — 새 프로젝트에 샘플 내용이 딸려 가지 않는다

샘플이 아닌 프로젝트를 `init` 으로 만들어 처음부터 써 보니, 샘플 프로젝트에서만 맞는 것들이 새 프로젝트의 사실처럼 들어가 있었다.

| 무엇이 | 전에는 | 이제는 |
|---|---|---|
| `verify` | 샘플 정답(CR-001)을 찾다가 자바 오류로 끝남. 그 앞 지표는 "0/0 (0%)" | 정답셋이 없으면 정확도 단계를 건너뛰고 이유와 정답을 두는 자리를 알려 준 뒤 끝까지 돈다. 정답이 일부만 있으면 있는 것만 잰다 |
| AI 지시문 | 샘플의 요구사항 번호(REQ-INF 등)와 계약 조항(제8조)으로 판정하라고 적혀 있음 | "기준선의 비기능 요구사항과 계약서의 해당 조항. 못 찾으면 `[확인 필요]`" |
| 단가 참고값 | 샘플 계약 파일 경로와 샘플 단가(55만 원 등)·할증률 | 비어 있음 — 화면 '단가·공수 기준'에서 이 프로젝트 것을 적는다 |
| 공통코드 | 못 찾았다고 말하면서 `project.yaml` 에 `TB_COMMON_CODE`, `db/data.sql` 을 적음 | 찾았을 때만 파일과 테이블 이름(INSERT 문에서 읽음)을 적는다. 못 찾으면 주석으로 자리만 남긴다 |
| 분석서 일정 | 아무도 정하지 않은 "변경관리위원회 승인 (목요일)", 일요일 반영, 투입 인원을 사실처럼 적음 | 운영 반영 절차가 등록되지 않았으면 단계 이름을 "변경 승인"으로 하고 요일·점검 시간·투입 인원에 `[확인 필요]` 를 붙인다. 일정 근거 첫 줄에 "기본 가정으로 계산 — 참고용"이라고 적는다 |
| 문자열로만 비교하는 값 | 등급이 enum 이 아니라 `"GOLD".equals(...)` 와 화면 선택 항목으로만 있으면 필수 후보 0건 — 빠뜨려도 게이트가 통과 | 같은 값 2개 이상을 두 곳 이상이 함께 나열하면 값 집합으로 본다. 나열한 곳이 필수 후보가 되고, 빠뜨리면 게이트가 거부한다 |
| 행 번호가 없는 엑셀 | 숫자 변환 오류로 못 읽음 | 읽는다 (행·칸 번호는 규격상 생략할 수 있다) |
| 빈 소스 폴더 | `init` 은 말없이 통과, `verify` 는 javac 오류로 죽음 | `init` 이 "자바 소스가 하나도 없습니다"라고 알리고, `verify` 는 그 이유로 실패한다 |
| `--source` 상대 경로 | 새 프로젝트 폴더 기준으로만 찾음 | 명령을 친 자리 기준으로 먼저 찾고, 없으면 프로젝트 폴더 기준 |
| 잘못 친 명령·없는 파일 | 자바 오류 줄이 줄줄이 나옴 | `오류: <이유>` 한 줄 (오류 줄을 보려면 환경변수 `RIPPLE_DEBUG=1`) |

- **운영 반영 절차를 등록하는 곳:** `project.yaml` 의 `infra` 가 가리키는 운영 환경 목록(`inventory.yaml`)의 `maintenance` (승인 회의 요일 `cab.day`, 정기 점검 시간 `regularWindow`, 사전 공지 `noticeDays`). 적어 두면 그대로 사실로 계산한다.
- **투입 인원:** `ripple-spec/rules/schedule-rules.yaml` 의 `team` 을 이 프로젝트 인원으로 고치고 `assumed: true` 를 `false` 로 바꾼다.
- **문자열 값 집합은 이름이 없다.** AI 는 분석 의도의 `valueSet` 에 이미 있는 값 하나(예: `GOLD`)를 적거나 키워드에 넣으면 된다 — 새 프로젝트의 지시문에 그렇게 적혀 있다. 한 곳에만 나열된 값은 우연일 수 있어 집합으로 보지 않는다.
- **샘플 프로젝트와 이미 만든 프로젝트는 그대로다.** 바꾼 문구는 `init` 이 새로 놓는 설정에만 들어간다. 이미 만든 프로젝트의 `ripple-spec` 은 건드리지 않으니, 위 표의 샘플 문구가 남아 있으면 손으로 고친다. `--from` 으로 다른 프로젝트 설정을 본뜨면 그 설정이 그대로 간다.

확인한 것: 테스트 169건 통과(6건 추가 — 새 프로젝트 설정에 샘플 문구가 남지 않는지, 공통코드 테이블 읽기, 정답셋 없는 `verify`, 문자열 값 필수 후보, 일정 가정 표시, 행 번호 없는 엑셀), 샘플 프로젝트 `verify` 통과와 지표 불변(값 집합 5개, 후보 재현율 0.99, 필수 후보 정밀도 1.00), 화면 테스트 65/65. 가짜 프로젝트(enum 없이 등급을 문자열로 비교)를 새로 만들어 같은 분석을 다시 돌렸다 — 필수 후보 0건 → 2건(서비스의 등급 분기, 화면의 등급 선택), 화면을 빼고 내면 게이트가 거부, 분석서에 "변경관리위원회"·"제8조"·샘플 계약 파일 이름이 없음.

**하지 않은 것:** 값이 한 곳에만 나열된 경우(예: 서비스 한 군데에서만 비교)는 여전히 필수 후보가 아니다 — 키워드 후보로만 나온다. 공휴일은 여전히 일정에 넣지 않는다.

#### 0.6.10 — 대시보드는 자기 화면에서 온 요청만 받는다

대시보드는 이 컴퓨터(127.0.0.1)에서만 열리지만, **같은 브라우저에 열려 있는 다른 웹 페이지**가 127.0.0.1 로 몰래 요청을 보내는 것은 막지 못하고 있었다. 화면 검사가 걸린 곳은 단가 저장·설계 올리기·시험 도구 다섯 군데뿐이어서, 나머지 쓰기 요청(기준 산출물 교체, 분석 시작·재생, API 방식 실행, 프로젝트 전환·만들기, 승인, 지식 문서 올리기·승인·삭제, 템플릿 등록, 연동 반영)은 누가 보냈는지 확인하지 않았다. 실제로 다른 사이트 주소를 붙인 요청 한 번으로 기준 산출물이 교체됐다.

이제 **모든 요청이 문 하나를 거친다.**

| 검사 | 막는 것 |
|---|---|
| 주소(Host)가 `127.0.0.1`·`localhost` 가 아니면 화면 파일까지 전부 거부 | 다른 사이트 이름을 이 컴퓨터로 돌려 내용을 읽어 가는 수법 |
| `/api` 는 다른 사이트에서 온 요청(Origin, Sec-Fetch-Site)이면 읽기도 거부 | 다른 페이지가 보낸 읽기 — 읽기만 해도 파일이 생기는 경로 포함 |
| 읽기가 아닌 요청은 화면이 붙이는 `X-Ripple` 머리말이 있어야 함 | 다른 페이지가 보낸 쓰기·실행 전부 (브라우저는 다른 사이트가 이 머리말을 붙이지 못하게 막는다) |

- **분석 번호로 폴더를 벗어나지 못한다.** 번호에 `../`, 경로 구분자, 드라이브 표기가 있으면 "없는 세션"으로 끝난다.
- **보고서는 `reports/<분석 번호>.md` 만 읽는다.** 분석 파일에 적힌 보고서 경로가 다른 파일을 가리키면 그 파일을 읽지 않고 분석 내용으로 보고서를 다시 만든다.
- **주소의 `%` 표기가 잘못되면** 연결을 끊지 않고 이유를 돌려준다 (400).
- **화면을 쓰는 방법은 그대로다.** 화면은 원래 모든 요청에 머리말을 붙이고 있었다. 화면을 거치지 않고 `curl` 등으로 쓰기 요청을 직접 보내던 스크립트가 있다면 `-H "X-Ripple: 1"` 을 붙여야 한다 (읽기는 그대로).

확인한 것: 테스트 163건 통과(2건 추가 — 쓰기 경로 16개를 머리말 없이·다른 사이트 출처로 보내 전부 403, 거부된 요청이 기록을 남기지 않음, 다른 주소·다른 사이트 읽기 403, 번호·보고서 경로로 다른 파일 읽기 실패), 화면 테스트 65/65. 새 빌드를 띄워 지난번에 통했던 요청을 그대로 다시 보냈다 — 기준 산출물 교체 403(파일 변화 없음), API 방식 실행·분석 시작·재생·프로젝트 전환 403, 다른 주소 읽기 403, 화면에서 온 요청은 200.

**막지 않는 것:** 이 컴퓨터에서 직접 도는 다른 프로그램. 머리말을 붙이면 요청할 수 있고, 그런 프로그램은 어차피 파일을 직접 고칠 수 있다. 프로젝트 전환은 화면에서 고른 폴더라면 어느 폴더든 받는다.

#### 0.6.9 — 산출물을 한글(.hwpx)과 PDF 로도 내려받는다

산출물 초안은 엑셀·워드·마크다운으로만 나왔다. 이제 **한글(.hwpx)** 과 **PDF** 가 더해져 다섯 형식이다. 화면의 산출물 탭에 [한글] [PDF] 단추가 생겼고, 명령은 `--format hwpx`, `--format pdf` (`all` 에도 들어간다).

| 형식 | 모양 | 만드는 방법 |
|---|---|---|
| 한글 `.hwpx` | 세로 A4 — 제목·표지 표·구역 제목·문단·표 | 리플이 직접 쓴다 (한글 표준 개방형 문서, 외부 라이브러리 없음) |
| PDF | 가로 A4 — 워드와 같은 내용, 화면 캡처 포함, 표 머리 쪽마다 반복 | 이 PC 의 Edge·Chrome 으로 인쇄한다 (고객 보고서 PDF 와 같은 방식) |

- **PDF 는 브라우저가 있어야 한다.** Edge·Chrome 을 못 찾으면 사유와 함께 만들지 않는다 (`--format all` 에서는 PDF 만 건너뛴다). 다른 위치의 브라우저는 환경변수 `RIPPLE_BROWSER` 로 알려 준다. 글꼴은 그 PC 의 것(윈도우는 맑은 고딕)이 파일 안에 들어간다.
- **한글 파일에는 그림을 넣지 않는다.** 화면 캡처가 있는 문서는 설명과 파일 이름만 적는다. 캡처가 들어가야 하면 워드나 PDF 로 받는다.
- **옛 한글 형식(`.hwp`)은 만들지 않는다.** `.hwpx` 는 한글 2014 이후 버전에서 열고, 거기서 `.hwp` 로 저장할 수 있다.
- **회사 양식에 채우는 것은 여전히 워드·엑셀만이다.** 한글·PDF 는 등록한 양식이 있어도 리플 기본 모양으로 나온다.

확인한 것: 테스트 161건 통과(4건 추가), `verify` 통과, 화면 테스트 65/65(한글·PDF 내려받기 2건 추가). 한글 파일은 꾸러미 구조(mimetype 이 맨 앞·압축 없음, 필요한 XML 7개), 표의 칸 주소와 폭 합, 본문이 쓰는 모양 번호가 모두 정의되어 있는지를 검사했고, 리플의 한글 읽기로 다시 읽어 산출물 14종의 제목·구역·표 내용이 그대로 나오는 것을 봤다. PDF 는 실제 분석으로 분석설계서 9쪽·요구사항 정의서 3쪽을 만들어 가로 A4·한글 글꼴 포함을 확인했고, 다시 읽어 글자가 그대로 뽑히는 것을 봤다. 만드는 중에 표 안 코드의 줄바꿈이 사라지는 문제를 찾아 고쳤다.

**확인하지 못한 것: 한글 프로그램에서 실제로 열리는지.** 이 PC 에는 한글이 없어서 열어 보지 못했다. 구조는 규격대로 썼지만 한글이 까다롭게 보는 부분이 있을 수 있다 — 고객에게 내기 전에 한글에서 한 번 열어 확인해야 한다. 안 열리면 워드(.docx)를 한글에서 열어 저장하는 길이 있다. PDF 는 맥·리눅스에서 만들어 보지 않았다.

#### 0.6.8 — 화면에서 단가와 공수 기준을 고친다

단가·공수 기준은 가정치로 들어 있어서 프로젝트마다 계약과 팀 실적에 맞게 고쳐야 한다. 지금까지는 설정 파일(`ripple-spec/rules/rate-card.yaml`, `effort-reference.yaml`)을 직접 고치고 `ripple manifest --write` 를 돌려야 했다. 이제 왼쪽 메뉴 **단가·공수 기준**에서 고친다.

| 고칠 수 있는 것 | 쓰이는 곳 |
|---|---|
| 역할별 계약 단가(원/MD), 야간·휴일 할증, 긴급 할증 | '검토·승인'의 [계약 단가 불러오기] 가 채워 주는 참고값 |
| 고칠 곳 하나의 공수 — 소스·SQL·화면·테이블·공통코드, 고칠 때/새로 만들 때 (최소~최대 MD) | 참고 공수 계산 |
| 산출물 한 건 고치기, 회귀 시험 한 건, 관리·여유(%) | 참고 공수 계산 |
| 역할 배분(%) — 합이 100% 여야 한다 | 역할별 공수·금액 |

- **하나라도 걸리면 아무것도 저장하지 않는다.** 최소가 최대보다 크다, 배분 합이 100% 가 아니다, 숫자가 아니다 — 걸린 것을 모두 사유와 함께 보여 준다.
- **이미 끝난 분석의 숫자는 바뀌지 않는다.** 저장한 뒤 새로 하는 분석부터 새 기준으로 계산한다. 분석마다 어느 규칙 버전으로 계산했는지 남아 있다.
- 저장하면 규칙 버전(specHash)이 바뀌고, 전 파일은 작업 폴더의 `rules-history/` 에 남고, 무엇을 무엇으로 바꿨는지 결정 기록(`decisions.tsv`)에 남는다. 파일의 주석과 다른 부분은 그대로 둔다.
- **금액 확정은 여기서 하지 않는다.** 여기서 고치는 단가는 불러오기용 참고값이다. 금액은 여전히 변경요청마다 '검토·승인'에서 담당자가 확인하고 저장해야 확정된다.
- 여기서 고치지 않는 것: 인프라 작업 단위, 위험도 규칙, 역할 종류 자체(추가·삭제) — 설정 파일에서 고친다.

확인한 것: 테스트 157건 통과(2건 추가), `verify` 통과, 화면 테스트 63/63(기준 보기·걸리는 값 거부·모바일 3건 추가). 실제 브라우저로 저장소 사본에서 — 걸리는 값 3개를 넣어 거부되고 규칙 버전이 그대로인 것, 고쳐서 저장하면 파일·결정 기록·`rules-history/` 에 남는 것, 같은 변경요청을 다시 분석하면 화면 수정 공수가 0.3~1.0 → 0.3~2.25 로, 합계가 5.39~15.84 → 5.39~21.84 MD 로 바뀌고 먼저 한 분석은 그대로인 것, '검토·승인'의 계약 단가 불러오기가 고친 값(개발 700,000)과 비운 값(테스트 빈칸)을 따르는 것.

확인하지 못한 것: 대시보드를 켜 둔 채 채팅(MCP)으로 분석할 때 — 채팅 쪽은 따로 뜬 프로그램이라 새 기준은 그 프로그램이 다시 시작된 뒤부터 적용된다. 여러 사람이 같은 폴더의 기준을 동시에 고치는 경우.

#### 0.6.7 — 연계 갱신이 프로그램 번호와 파일 경로를 같은 대상으로 잇는다

연계 갱신(`relink`)은 이전 분석과 새 분석의 '고칠 곳'을 대상 이름으로 견준다. 같은 곳을 다르게 적으면 "하나 빠지고 하나 생겼다"로 나왔고, 올려 둔 설계도 이어지지 않았다. 0.6.0 에서 화면(화면 번호 ↔ 템플릿 파일)만 고쳤고, 프로그램은 그대로였다.

**이제 같은 대상으로 보는 것**

| 이전 분석 | 새 분석 | 판단 기준 |
|---|---|---|
| 화면 번호 `SCR-001` | 그 화면의 템플릿 파일 | 화면 설계서 (0.6.0 부터) |
| 프로그램 번호 `PGM-030` | 그 프로그램의 파일 경로 | 프로그램 목록 |
| `.\src\main\…\Foo.java` | `src/main/…/Foo.java` | 역슬래시·앞의 `./` 만 다른 같은 경로 |
| 앞이 더 붙은 경로 | 프로그램 목록에 적힌 소스 기준 경로 | 폴더 경계에서 끝이 같고, 닿는 프로그램이 하나일 때 |

```
달라진 것: 요청 같음 · 고칠 곳 추가 0 · 빠짐 0 · 내용 바뀜 0 · 이름만 달라진 같은 대상 2
    같은 프로그램입니다 (PGM-030) — 이전 분석은 'PGM-030', 새 분석은 'src/main/java/com/example/shop/member/MemberGrade.java' 로 적었습니다
    같은 프로그램입니다 (PGM-027) — 이전 분석은 '.\src\main\java\…\GradeService.java', 새 분석은 'src/main/java/…/GradeService.java' 로 적었습니다
```

- 이전 이름으로 올린 설계는 새 이름의 설계로 이어진다.
- **추측해서 잇지 않는다.** 프로젝트의 화면 설계서·프로그램 목록에 적힌 것만 잇는다. 한 곳에 닿는 이름이 한쪽에 둘 이상이면 어느 것인지 모르므로 잇지 않는다. SQL 구문(`Mapper.구문`)은 잇지 않는다 — 같은 매퍼의 다른 구문을 같은 곳으로 보면 안 된다.
- 함께 고친 것: 프로그램 목록의 경로가 역슬래시나 `./` 로 적혀 있어도 고칠 곳에 프로그램 번호가 붙는다(전에는 글자가 똑같아야 붙었다).

확인한 것: 테스트 155건 통과(2건 추가), `verify` 통과, 같은 CR 을 두 번 분석한 자료에서 이전 분석의 대상 둘을 프로그램 번호·역슬래시 경로로 바꿔 `ripple relink` 를 돌려 위 출력이 나오는 것.

확인하지 못한 것: 실제 AI 가 프로그램 번호를 대상 이름으로 적은 분석. 지금 검사 규칙으로는 이미 있는 소스 대상은 실제 파일 경로여야 통과하므로, 이 경우는 새로 만드는 대상(`newItem`)이나 예전 방식으로 만든 분석에서 생긴다.

#### 0.6.6 — 화면에서 설계를 적고, 화면에서 시험을 돌린다

설계 내용 올리기(`ripple design`)와 화면 시험(`ripple test-kit` → `npx playwright test`)은 명령줄로만 할 수 있었다. 둘 다 분석 상세 화면에서 하게 했다.

**산출물 탭 — 설계 내용**

분석이 찾은 변경 대상마다 '지금 동작 · 바꿀 내용 · 근거(경로:줄)'를 적고 저장한다. 분석설계서의 '바꿀 내용' 칸에 들어간다. 설계 파일(.json)을 올려도 된다.

- 검사는 명령줄과 같다 — 분석이 찾지 않은 대상, 바꿀 내용이 빈 것, 실제로 없는 줄을 근거로 든 것은 받지 않는다. **하나라도 걸리면 전부 받지 않고** 사유를 보여 준다.
- 적지 않은 곳은 전처럼 `[확인 필요]` 로 남는다. 설계가 옳은지는 리플이 검사하지 못한다.

**테스트 탭 — 시험 돌리기**

| 순서 | 누르면 | 비고 |
|---|---|---|
| 1 시험 도구 | 시험 폴더에 Playwright 도구와 스크립트 뼈대를 만든다 | 이미 적어 둔 스크립트는 그대로 둔다 |
| 2 테스트케이스 | 스크립트를 화면에서 보고 고쳐 저장한다 | 뼈대만 있으면 0건 — 무엇을 누르고 확인할지는 사람이나 AI 가 적는다. 전 것은 `.bak` 으로 남는다 |
| 3 준비 | `npm install`, `npx playwright install chromium` | Node.js 필요. 인터넷에서 내려받는다. 처음 한 번 |
| 4 실행 | 앱 주소·수행자를 적고 `npx playwright test` | 진행 기록이 화면에 올라오고, 끝나면 시험 기록 표와 결과서 받기가 갱신된다 |

- **리플은 시험을 지어내지 않는다.** 테스트케이스가 0건이면 실행이 잠긴다. 성공·실패는 스크립트의 확인(expect)이 정하고, 틀리면 실패로 기록된다.
- **정해진 명령만 돌린다.** 화면에서 받은 앱 주소·수행자는 명령줄이 아니라 환경 변수로만 넘긴다. 20분이 지나면 멈춘다.
- **이 화면에서 온 요청만 받는다.** 파일을 쓰거나 명령을 돌리는 요청은 리플 화면이 붙이는 머리말이 있어야 하고, 주소가 이 PC(127.0.0.1)여야 한다 — 다른 웹 페이지가 브라우저를 통해 몰래 스크립트를 바꾸고 돌리는 것을 막는다.

확인한 것: 테스트 153건 통과(4건 추가), `verify` 통과, 화면 테스트 60/60(설계 적기, 시험 도구·스크립트 저장·실행 잠금 2건 추가). 실제 브라우저로 끝까지 눌러 본 것 — 없는 줄을 근거로 든 설계는 거부되고 작성 수가 그대로, 실제 줄로 고치니 받아서 분석설계서에 '바꿀 내용'과 작성자가 들어감 / 시험 도구 만들기 → 테스트케이스 2건 저장 → 준비(11초) → 실행(10초) → 시험 기록에 성공 1건, 일부러 틀린 기대를 적은 1건은 실패로 기록.

확인하지 못한 것:
- 위 실행은 **리플 대시보드 화면을 시험 대상 앱 삼아** 돌린 것이다. 분석 대상 업무 시스템을 띄워 놓고 돌린 것이 아니다.
- 준비 단계는 이 PC 에 Playwright 브라우저가 이미 있어서 금방 끝났다. 처음 내려받는 PC, 사내망(프록시)에서는 보지 못했다.
- macOS·Linux 에서의 실행, 20분 시간 초과로 멈추는 것은 돌려 보지 않았다.

남은 한계:
- 돌리는 중에 화면에서 멈출 수는 없다(시간 초과만). 대시보드를 끄면 진행 기록은 사라진다(시험 기록 파일은 남는다).
- 테스트케이스를 화면에서 대신 써 주지는 않는다. '시험 시키기' 문구로 AI 에게 맡기거나 직접 적는다.
- 손으로 한 시험(`ripple evidence`)을 화면에서 올리는 것은 아직 없다.

#### 0.6.5 — 화면 테스트를 지금 화면에 맞췄다

화면 테스트와 스크린샷은 0.2 때(2026-11-23) 것이었다. 그 뒤 생긴 화면은 시험에 없었고, 스크린샷에도 없었다.

**그대로 돌려 보니** 47건 중 2건이 깨져 있었다 — '새 변경 요청' 화면에 산출물 템플릿 올리는 곳이 생기면서 파일 넣는 칸이 둘이 됐는데, 시험이 칸을 하나로 알고 있었다. 화면은 멀쩡했고 시험이 낡은 것이었다.

**넣은 시험 11건** (47 → 58건, 모두 통과)

| 화면 | 확인하는 것 |
|---|---|
| 새 변경 요청 | 산출물 템플릿(워드·엑셀) 올리는 곳 |
| 분석 상세 · 산출물 | 22종 목록과 상태(받을 수 있음·더 필요·못 만듦·사람이 작성), 워드 내려받기 |
| 분석 상세 · 테스트 | 시험 항목·시험 기록·결과서 받기 단추(기록이 없으면 잠김) |
| 기준 산출물 | 6종 현황, 소스 대조 5건, 맞지 않는 파일은 사유와 함께 받지 않음, 빈 양식 내려받기 |
| 프로젝트 | 목록·폴더 열기·새로 만들기 칸(빈 칸이면 만들기 잠김) |
| 실제 AI 분석 | AI 가 실제로 분석한 기록 17건 |
| 모바일 | 기준 산출물·실제 AI 분석 화면 가로 넘침 |

**시험이 잡은 화면 결함 1건.** 기준 산출물 화면이 모바일(390px)에서 가로로 넘쳤다(436px) — 카드 최소 폭이 420px 로 고정돼 있었다. 고쳤다.

**스크린샷**을 모두 다시 찍었다 — 있던 41장(작은 그림 포함)을 갱신하고 새 화면 7장(작은 그림 5장)을 넣었다. 프로젝트 목록과 시험 폴더는 시험하는 PC 의 실제 폴더 경로라, 가상 값으로 바꿔 찍는다(화면에 실제 경로가 보이면 시험이 실패한다).

화면 테스트가 하지 않는 것: 프로젝트를 실제로 만들거나 바꾸기, 기준 산출물·산출물 템플릿을 실제로 올려 저장하기(저장소 파일이 바뀐다 — 올리기는 받지 않는 경우만 본다), 연계 갱신 카드(같은 CR 을 두 번 분석한 자료가 시험 자료에 없다), 시험 기록이 있을 때의 테스트 탭. 올려서 저장되는 것은 0.6.2 에서 따로 화면 시험을 했다.

```bash
pip install playwright && python -m playwright install chromium   # 처음 한 번
python ripple-web/ui-test/run_ui_test.py                          # Windows: scripts\ui-test.bat
```

#### 0.6.4 — 채팅(플러그인) 흐름을 끝까지 돌려 보고, 막힌 곳을 고쳤다

플러그인으로 설치해 채팅으로 쓰는 길은 0.5.0 부터 있었지만, 새 프로젝트(JPA, 기준 산출물을 화면으로 올린 것)에서 사람 문장 하나로 분석서까지 가는지는 확인한 적이 없었다. 이번에 돌려 봤다.

**어떻게 돌렸나.** 리플을 본 적 없는 새 AI(Claude)에게 플러그인이 주는 것만 줬다 — 서버 안내, 도구 설명, 단계 지시문, 스킬 문서 하나. 리플 소스·README·이전 기록과 분석 대상 소스를 직접 읽는 것은 막았다. 도구는 플러그인이 띄우는 것과 같은 명령(`java -jar bin/ripple.jar mcp`)에 실제 MCP 통신으로 불렀고, 모든 호출을 기록했다. 요청 문장은 "회원가입할 때 비밀번호를 10자 이상에 특수문자를 꼭 넣도록 바꿔 달라는 요청이 왔어. 어디가 바뀌는지 영향도 분석해줘."

| | 고치기 전 (0.6.3) | 고친 뒤 (0.6.4) |
|---|---|---|
| 끝까지 갔나 | 분석서까지 감 | 분석서까지 감 |
| 도구 호출 | 34번 | 27번 |
| 거부 | 1번 — `SCOPE.boundary.rewrite.requirementId 필수 항목이 없습니다` | 0번 |
| 영향 항목 | 7건 (화면과 그 화면의 파일을 둘 다 넣어 공수가 두 번 잡힘) | 4건 |
| 참고 공수 | 2.97~8.88 MD | 2.15~6.18 MD |

두 번 모두 판정은 '변경(유상 협의)', 근거 REQ-MBR-001, 위험도 하. 요청 부서·희망 완료일·허용 특수문자처럼 요청 문장에 없는 것은 지어내지 않고 `[확인 필요]` 로 남겼다.

**고친 것** — 첫 실행에서 AI 가 추측해야 했던 곳들이다.

| 막힌 곳 | 고친 내용 |
|---|---|
| 범위 판정의 `rewrite` 안에 무엇을 적는지 지시문에 없어 거부됨 | 세 답의 형식과 '해당 없음'을 적는 법(`false`·`null`)을 지시문에 적음 |
| 제한이 아예 없던 입력에 규칙을 새로 넣는 요청의 변경 유형이 모호 | 상수가 없으면 화면·입력 변경으로 낸다고 명시. 키워드에 항목 이름과 입력 이름을 함께 넣으라고 안내 (그래야 필수 후보가 나온다) |
| 화면과 그 화면의 템플릿 파일을 둘 다 넣어 공수가 두 번 잡힘 | 화면 번호가 있으면 화면 하나로 적는다고 명시. 테스트 코드, 수정은 없지만 동작이 바뀌는 곳을 적는 법도 추가 |
| `ripple_get_screen` 이 화면을 여는 메서드만 보여 주고 서비스·테이블이 비어 있음 | 폼이 보내는 요청을 받는 메서드 → 인터페이스의 구현체 → JPA 리포지토리가 다루는 테이블까지 잇는다. 입력 칸과 지금 걸린 제한도 함께 준다 |
| `ripple_search_code` 가 50건에서 말없이 끊김 | 끊겼으면 `truncated`·전체 건수를 돌려준다. `build`·`node_modules`·`.git` 은 찾지 않는다 |
| 도구 설명이 '샘플 프로젝트' 로 적혀 있음 | '분석 대상 프로젝트의 소스 폴더' 로 고침 |
| 확인 사항에 `[확인 필요]` 가 두 번 찍힘 | 한 번만 찍는다 |

확인한 것: 테스트 149건 통과(화면 단면 시험 1건 추가), `verify` 통과, 위 두 번의 실행(호출 기록으로 거부 횟수·완료 확인), Claude Code 가 플러그인의 MCP 서버를 새 프로젝트 폴더에서 연결하고 도구 17개를 잡는 것.

확인하지 못한 것:
- **Claude Code 화면에서 사람이 직접 말해 끝까지 가는 것.** 시험한 PC 의 Claude 명령줄 로그인이 만료돼 실제 채팅 세션은 돌리지 못했다. 위 시험은 같은 서버·같은 통신·같은 지시문이지만, 스킬이 자동으로 불리는지와 도구 승인 창은 거치지 않았다.
- 화면 켜기(`ripple_open_dashboard`)는 이 시험에서 건너뛰었다.
- 두 번째 실행의 지시문 예시(`password`, `signUp`)가 시험한 요청과 같은 낱말이다 — 다른 요청에서도 필수 후보가 잘 나오는지는 따로 봐야 한다.
- 확인 사항이 한 번만 찍히는 것은 코드만 고쳤고 새 분석서로 다시 보지는 않았다.

남은 한계:
- 추적 단계에서 새로 생긴 확인 사항은 분석서 9장이 아니라 개선 제안에 들어간다.
- 후보 43건 가운데 필수 5건을 뺀 나머지는 이름이 비슷하다는 정도의 후보가 많다. 테스트 코드는 후보에 나오지 않아 AI 가 검색으로 찾는다.
- 안 쓰이는 조각 화면도 입력 칸이 있으면 필수 후보로 나온다 (넣을지 뺄지는 사유와 함께 AI 가 정한다).
- 소스 폴더에 빌드 파일이 없으면 라이브러리 의존성은 확인할 수 없다.

#### 0.6.3 — 엑셀 템플릿: 줄을 넣을 때 수식·범위를 함께 맞추고, 두 줄 머리글을 읽는다

0.6.0 의 엑셀 템플릿 채우기에는 한계가 셋 있었다 — 줄을 밀어 내려도 수식 범위는 그대로였고(합계가 `=COUNTA(C5:C5)` 로 남음), 차트·조건부 서식 범위도 그대로였고, 머리글이 두 줄이거나 세로로 병합된 표는 채우지 못했다. 셋 다 고쳤다.

**줄을 끼워 넣으면 엑셀에서 줄을 넣은 것처럼 함께 맞춘다.**

| 무엇 | 어떻게 |
|---|---|
| 수식 | 넣은 줄 아래를 가리키던 칸은 내리고, 채운 표를 끝까지 가리키던 범위는 넣은 줄까지 넓힌다 (`COUNTA(C6:C6)` → `COUNTA(C6:C10)`). 다른 시트에서 이 시트를 가리키는 수식도 맞춘다 |
| 조건부 서식·입력 제한(드롭다운) | 본 줄에 걸린 범위를 채운 줄까지 넓힌다. 규칙의 기준 칸(`$B6`)은 그대로 |
| 차트 자료 범위 | 채운 줄까지 넓힌다 |
| 이름 정의 | 인쇄 영역은 늘리고 인쇄 제목 줄은 그대로 |
| 엑셀 '표'(목록)·자동 필터 | 범위를 넓힌다 |
| 본 줄의 가로 병합 | 새 줄에도 같게 병합한다 |
| 본 줄의 계산 열 | 수식이 적힌 열(`=LEN(C6)`)은 새 줄에도 이어 채운다 — `$` 로 고정한 칸은 그대로 |

```
채운 표 1개
  양식 시트 '이슈·확인 사항' 4~5행의 표 [No, 구분, 이슈 내용, 출처, 진행 상태, 담당자, 조치 기한, 글자 수] ← 리플 issues (5행)
함께 맞춘 것
  양식 … 의 수식 열 1개를 아래 줄에도 이어 채웠습니다
  줄 4개를 끼워 넣으면서 아래 내용·병합 칸을 내리고 수식 3개, 조건부 서식·입력 제한 등 범위 2개, 이름 정의(인쇄 영역 등) 1개, 차트 자료 범위 2개를 맞췄습니다
  수식 값은 엑셀에서 열 때 다시 계산됩니다 (저장돼 있던 값은 채우기 전의 값이라 지웠습니다)
```

- **수식 값은 리플이 계산하지 않는다.** 저장돼 있던 값은 채우기 전의 값이라 지우고, 엑셀이 열 때 다시 계산하게 표시해 둔다. 엑셀이 아닌 뷰어로 열면 수식 칸이 비어 보일 수 있다.
- **수식은 지우지 않는다.** 리플 값이 들어갈 열에 수식이 적혀 있으면 그 표는 채우지 않는다. 수식만 있는 줄(합계)은 빈 줄로 보지 않는다.
- 글자 안의 `"C6"`, 함수 이름(`LOG10`), 다른 시트·다른 파일의 칸은 건드리지 않는다.

**두 줄 머리글을 읽는다.** 세로로 병합한 칸(`No`, `구분`)과 묶음 제목 아래 작은 제목(`이슈` 아래 `이슈 내용`·`출처`)이 섞인 머리글은 열마다 맨 아래 제목을 열 이름으로 본다. 아래 제목이 겹치면(계획·실적 아래 `시작일`이 둘) 묶음 제목을 앞에 붙여 가린다. 머리글은 세 줄까지 본다.

아직 안 되는 것: 피벗 표의 원본 범위(있으면 알린다), 넣은 곳을 걸쳐 세로로 병합한 칸, 본 줄에서 세로로 병합해 여러 줄을 묶는 표, 줄 높이 자동 맞춤(본 줄의 높이를 그대로 쓴다 — 글이 길면 잘려 보인다).

확인한 것: 테스트 148건 통과. 엑셀로 직접 만든 템플릿(두 줄 머리글·세로/가로 병합·합계 수식·조건부 서식·드롭다운·계산 열·인쇄 영역·다른 시트의 참조·차트)에 실제 분석을 채워 엑셀에서 열었다 — 건수 5, 계산 열 5줄, 조건부 서식 `$A$6:$G$10`, 드롭다운 B6~B10, 인쇄 영역 `$A$1:$G$14`, 요약 시트의 참조와 차트 5점이 모두 맞았다. 확인하지 못한 것: 다른 회사의 실제 엑셀 양식, 엑셀 '표'·피벗이 든 실제 파일(표 범위는 테스트로만 확인).

#### 0.6.2 — 기준 산출물을 화면에서 올린다

지금까지 기준 산출물 6종(요구사항 정의서·화면 설계서·프로그램 목록·테이블 정의서·테스트 케이스·추적표)은 정해진 이름의 엑셀을 `artifacts/` 폴더에 손으로 넣어야 했고, **열 순서가 리플과 같아야** 했다 (리플은 열 순서로 읽는다). 회사 양식 그대로는 넣을 수 없었다.

이제 화면 왼쪽의 **기준 산출물** 메뉴에서 종류마다 올린다. 명령으로도 된다.

```bash
java -jar bin/ripple.jar baseline --root <프로젝트 폴더>                                  # 6종의 지금 상태
java -jar bin/ripple.jar baseline add requirements <요구사항.xlsx> --root <프로젝트 폴더>   # 올리기
# 종류: requirements · screens · programs · tables · testcases · rtm
```

- **열 이름으로 맞춰 읽는다.** 열 순서가 달라도 되고, 제목·결재란이 머리글 위에 있어도 된다(위 20줄 안에서 머리글 줄을 찾는다). `요구사항 ID`·`업무 구분`처럼 흔히 쓰는 다른 이름도 받는다. 읽은 뒤 리플이 읽는 열 순서로 다시 적어 그 자리에 둔다.
- **무엇을 어디서 가져왔는지 그대로 보여 준다.**

```
요구사항 정의서 (기준선) 16행 → artifacts/requirements-baseline.xlsx (머리글 4행)
  요구사항ID ← 요구사항 ID
  분류 ← 업무 구분
  요구사항명 ← 요구사항명
  요구사항 내용 ← 요구사항 내용
  못 찾아 비운 열: [기준선 버전]
  읽지 않은 열: [No, 담당 부서]
```

- **못 맞추면 받지 않는다.** 꼭 있어야 하는 열을 못 찾으면 아무것도 저장하지 않고, 못 찾은 열과 그 파일의 머리글을 돌려준다 — `꼭 있어야 하는 열 [프로그램ID, 프로그램명, 경로] 을(를) 찾지 못했습니다. 가장 가까운 줄(1행)의 머리글: [번호, 이름, 비고]`. 내용을 지어내 채우지 않는다. 없는 열은 빈 칸이다.
- **소스와 맞는지 짚어 준다.** 화면 설계서의 템플릿, 프로그램 목록의 경로가 실제 소스에 있는 파일인지(안 맞으면 고칠 곳에 화면·프로그램 번호가 붙지 않는다), 추적표·테스트 케이스가 가리키는 요구사항·화면 번호가 있는 번호인지 센다 — `프로그램 목록의 경로 — 150건 가운데 소스에 있는 파일 150건`.
- 받은 원본은 `artifacts/원본/` 에 그대로 두고, 전에 있던 파일은 지우지 않고 `artifacts/이전/` 으로 옮긴다. 종류마다 **빈 양식**(리플이 읽는 열 이름만 적힌 엑셀)을 내려받을 수 있다.
- **이미 끝낸 분석은 바뀌지 않는다.** 올린 뒤 같은 CR 을 다시 분석하고 연계 갱신(`relink`)으로 산출물을 맞춘다.

한계: 엑셀(.xlsx)의 첫 시트만 읽는다. 머리글이 두 줄이거나 병합된 표, 워드·한글로 된 요구사항 정의서는 읽지 못한다 — 빈 양식에 옮겨 적어야 한다. 화면 설계서의 '템플릿'은 화면 템플릿 폴더 아래 경로, 프로그램 목록의 '경로'는 소스 폴더 기준 경로여야 소스와 이어진다(리플이 추측해 잇지 않는다).

확인한 것: 테스트 146건 통과(올리기 시험 4건 추가). 새로 만든 프로젝트의 화면에서 열 순서·이름을 바꾸고 제목 줄을 얹은 요구사항 정의서와 나머지 5종을 올려 0/6 → 6/6, 소스 대조 5항목 모두 맞음, 필수 열이 없는 파일이 거절되는 것을 확인했다. 화면 시험에서 파일 고르기 창은 스크립트로 대신 넣었다(창 자체는 자동으로 누를 수 없음). 확인하지 못한 것: 실제 사업의 회사 양식 엑셀.

#### 0.6.1 — JPA 프로젝트에서도 고칠 곳을 찾는다

0.6.0 까지 정적 분석은 MyBatis(SQL 매퍼) 기준이었다. 매퍼가 없는 JPA 프로젝트에서는 이름이 비슷한 파일만 후보로 나왔고 필수 후보가 하나도 없었다. 이제 **입력 항목 하나가 지나가는 길**을 따라간다.

```
화면의 입력 칸 (<form action> 안의 name / th:field)
  → 그 요청을 받는 컨트롤러 메서드 (@PostMapping 경로, @Valid 로 검증하는지)
  → 입력 항목 정의 (DTO 필드와 지금 걸린 검증 @Size·@NotBlank …)
```

실제 Spring Boot + JPA + Thymeleaf 프로젝트에 "회원가입 비밀번호 길이 제한" 요청을 넣은 결과 (같은 요청, 같은 낱말):

| | 0.6.0 | 0.6.1 |
|---|---|---|
| 후보 | 34건, 필수 0건 | 43건, 필수 5건 |
| 맨 위에 나오는 것 | 낱말 `password`·`member` 가 이름에 든 파일 (찾은 순서대로) | 가입 입력이 지나는 곳 5건 |
| 근거 | 클래스 첫 줄 | 그 필드·메서드·입력 칸의 줄 |

필수 5건은 이렇게 나온다.

```
* AuthController.java:72        입력을 받는 곳 AuthController#register (POST /auth/register) — SignUpRequestDTO 을 검증 없이 받음(@Valid 없음)
* RestMemberController.java:64  입력을 받는 곳 RestMemberController#signUp (POST /api/members/signUp) — SignUpRequestDTO 을 @Valid 로 검증해 받음
* SignUpRequestDTO.java:21      입력 항목 SignUpRequestDTO.password — 지금 검증 없음
* SCR-MBR-001 (signup.html:68)  입력 칸 name=password (지금 제한 required) → POST /auth/register
* signup-fragment.html:9        입력 칸 name=password (지금 제한 required) → POST /auth/register
```

같은 입력을 받는 곳이 둘이고 한쪽은 검증 없이 받는다는 것 — 한 곳만 고치면 다른 길로 제한을 피해 가입할 수 있다 — 까지 후보 단계에서 드러난다. 0.6.0 에서는 AI 가 소스를 읽다가 찾아야 했던 것이다.

- **필수가 되는 조건.** 요청의 낱말에 입력 항목 이름(`password`)과 그 입력을 가리키는 구체적인 낱말(`signUp`)이 함께 있을 때만 필수다. `password` 만 있으면 그 이름의 입력 항목이 모두 후보로 올라오되 필수는 아니다. 필수 후보는 지금까지처럼 영향 범위에 넣거나 제외 사유를 적어야 통과한다.
- **관련도 순으로 보여 준다.** 필수 → 입력 흐름 → 구체적인 이름 일치 → 흔한 낱말 일치. '회원(member)'처럼 어디에나 있는 낱말로만 걸린 파일은 뒤로 간다. AI 에게 넘기는 목록(필수 + 8건)도 이 순서다.
- **테이블 정의 파일이 없어도 분석한다.** 0.6.0 은 DDL 파일이 없으면 멈췄다. 이제 DDL 에 없는 테이블은 엔티티(`@Entity`·`@Table`·`@Column`·`@JoinColumn`)에서 읽고, 근거 줄은 엔티티 파일의 줄이다. DDL 이 있으면 DDL 이 먼저다. 소문자로 쓴 DDL, 한 줄에 컬럼을 여럿 적은 DDL 도 읽는다.
- **인터페이스로 부른 호출도 거슬러 간다.** `memberService.signUp()` 처럼 인터페이스로 부르면 구현체(`MemberServiceImpl`)에서 컨트롤러·화면까지 이어지지 않던 것을 이었다.
- MyBatis 프로젝트의 결과는 그대로다 (`verify` 의 후보·게이트 지표 통과).

아직 따라가지 못하는 것: 자바스크립트(fetch·ajax)로 보내는 요청과 화면의 연결, 메서드 이름으로 만드는 조회(`findByLoginId`)·QueryDSL 이 건드리는 컬럼, 컨트롤러가 받은 값을 엔티티에 옮겨 담는 곳(빌더·매퍼). 이런 곳은 이름 일치 후보로만 나온다.

확인한 것: 테스트 142건 통과(JPA 프로젝트 시험 5건 추가), `verify` 통과, 위 실제 프로젝트에서 같은 요청으로 전후 비교. 확인하지 못한 것: 다른 JPA 프로젝트, 이 후보로 AI 가 채팅에서 분석을 끝까지 마치는 것.

##### 새 프로젝트에서 처음부터 끝까지 쓰는 순서

0.6.0 에서 "확인하지 못한 것"으로 남겼던 흐름을 실제 프로젝트 하나로 끝까지 돌려 봤다. 순서는 이렇다.

```bash
# 1) 프로젝트 만들기 — 소스는 복사하지 않고 경로만 적는다. 무엇을 찾았고 무엇이 없는지 돌려준다
java -jar bin/ripple.jar init <프로젝트 폴더> --name "프로젝트 이름" --source <소스 폴더>

# 2) 화면 열기 — 요청을 글로 적으면 요청서 초안(CR-9xx)을 만들고 분석을 시작한다
java -jar bin/ripple.jar dashboard --root <프로젝트 폴더>

# 3) (있으면) 기준 산출물 6종을 올리고 같은 CR 을 다시 분석한다 — 화면의 '기준 산출물' 메뉴, 또는
java -jar bin/ripple.jar baseline add requirements <요구사항.xlsx> --root <프로젝트 폴더>   # screens · programs · tables · testcases · rtm 도 같은 방식

# 4) 다시 분석한 결과에 산출물을 맞춘다 — 계획을 먼저 보고, 범위를 골라 적용한다
java -jar bin/ripple.jar relink <새 분석 번호> --root <프로젝트 폴더>
java -jar bin/ripple.jar relink <새 분석 번호> --scope docs,design,tests --apply --root <프로젝트 폴더>

# 5) 산출물 받기 — 등록한 회사 양식(워드·엑셀)이 있으면 그 양식에 채운다
java -jar bin/ripple.jar deliverable <분석 번호> --type all --format xlsx --root <프로젝트 폴더>
```

- **기준 산출물이 없을 때와 있을 때 결과가 다르다.** 같은 요청이 기준 산출물 없이는 `신규`(견줄 요구사항이 없음)로, 넣고 나서는 `변경`(기준 요구사항 원문 인용)으로 판정됐고, 요구사항·화면·프로그램·시험 번호가 `[확인 필요]`에서 실제 번호로 바뀌었다. 기준 산출물은 리플이 만들어 내지 않는다.
- 초안으로 만든 CR 은 번호(`CR-901`)만으로 다시 시작할 수 있다.
- 기준 산출물을 넣으면 같은 화면이 파일 경로에서 화면 번호로 이름만 바뀐다. 연계 갱신은 이것을 "이름만 달라진 같은 화면"으로 알아보고 빠짐·추가로 세지 않으며, 올린 설계도 새 이름으로 이어 싣는다. (0.6.7 부터 프로그램 번호 ↔ 파일 경로도 같다.)
- 채팅(플러그인)으로 쓸 때는 1) 뒤에 그 폴더에서 Claude Code 를 열고 요청을 말하면 된다.

#### 0.6.0 — 남은 산출물 10종, 엑셀 템플릿에 직접 채우기, 새 프로젝트 만들기

0.5.0 까지 산출물 탭에 "아직 못 만듦"으로 남아 있던 10종을 만든다. 산출물 22종 가운데 리플이 내놓는 것이 18종(문서 15종 + 화면에 있는 3종)이 됐고, 남은 4종(변경 승인서, UAT 확인서, 검수 확인서, 회의록)은 사람이 쓰고 서명하는 문서라 만들지 않는다.

| 새 산출물 (`--type`) | 무엇으로 채우나 | 비워 두는 것 |
|---|---|---|
| 요구사항 추적표 (`rtm`) | 요구사항 → 설계 번호 → 고칠 곳 → 시험 번호·결과. 기준선 추적표로 요구사항을 잇는다 | 설계·시험이 없으면 `미작성`·`미수행`으로 적고 빠진 연결을 센다 |
| 프로그램 변경 목록 (`programs`) | 고칠 곳마다 프로그램 ID·신규/수정·근거, 고치지 않는 곳과 사유 | 담당·완료일은 `[수행 후 기재]` |
| 코드 리뷰 결과서 (`codeReview`) | 대상별 변경 내용, 올린 설계, 분석이 낸 확인 항목 | 리뷰 결과·지적 사항 — 리뷰는 사람이 한다 |
| 배포 요청서 (`deploy`) | 변경 항목, 서버별 작업 순서·방식, 사전 확인 목록 | 승인자·배포 시각·결과 |
| 데이터 전환 결과서 (`dataMigration`) | 테이블·코드값 변경 대상과 현행 컬럼 | 전환 건수·검증 결과. 대상이 없으면 "전환 대상 없음"으로 나온다 |
| 가동보고서 (`goLive`) | 계획값(반영일·범위·시험 결과 요약) | 실제 반영 결과·가동 후 이슈 |
| 매뉴얼 변경분 (`manual`) | 바뀌는 화면·주소·변경 내용, 시험 캡처 유무, 함께 고칠 운영 문서 | 매뉴얼 문장 — 리플은 문장을 쓰지 않는다 |
| 완료 보고서 (`completion`) | 요청·판정·공수 계획, 산출물 상태, 남은 확인 사항 | 실적·확인 서명 |
| 중간 보고서 (`progress`) | 단계별 상태, 미결 사항, 다음 할 일 | 진척률·담당·기한 |
| 이슈·리스크 관리대장 (`issues`) | 위험 요인·점수·근거, 확인 요청·일정 경고 | 담당·기한·조치 결과 |

원칙은 그대로다. **분석 결과, 올린 설계, 검사를 통과한 시험 기록에 있는 것만 옮긴다.** AI 를 다시 부르지 않고, 모르는 칸은 `[확인 필요]`, 해 봐야 아는 칸은 `[수행 후 기재]`다. 가동·완료 보고서는 계획값이 채워진 뼈대이고, 실제 결과는 사람이 적는다.

**엑셀 템플릿에 직접 채운다.** 0.5.0 까지 엑셀 양식은 구역·열 구성만 따랐다. 이제 워드 양식처럼 그 파일에 채운다 — 시트·서식·열 너비·결재란은 그대로 두고, 머리글 아래를 행으로 채우고(머리글 바로 아래 줄의 서식을 본으로), 항목 칸과 `{{표시}}`를 채운다. 줄이 모자라면 아래 내용과 병합 칸을 밀어 내린다. 이미 값이 적힌 표는 덮어쓰지 않는다. 등록(`template add`, 화면의 템플릿 올리기)해 두면 그 산출물을 **엑셀로 받을 때** 자동으로 쓰이고, 한 번만 채우려면 `fill <분석 번호> <양식.xlsx> --type …` 이다.

```
채운 표 1개
  양식 시트 '이슈·확인 사항' 4행의 표 [No, 구분, 이슈 내용, 출처, 진행 상태, 담당자, 조치 기한] ← 리플 issues (5행)
채운 항목 칸 2개: 프로젝트, 변경요청 번호
  줄을 밀어 내린 곳에 수식이 있습니다 — 합계 같은 수식의 범위를 확인하세요 (0.6.3 부터는 수식·범위를 함께 맞춘다)
```

- ~~수식은 고치지 않는다.~~ 0.6.3 에서 수식·조건부 서식·차트·인쇄 영역 범위를 함께 맞추게 됐다 (피벗 표만 그대로).
- ~~머리글이 두 줄이거나 세로로 병합된 표는 맞추지 못한다.~~ 0.6.3 에서 읽게 됐다. 무엇을 못 채웠는지는 워드 양식과 같은 형식으로 알려 준다.
- 열 이름 맞추기가 넓어졌다 — 양식의 열 이름이 리플 열 이름을 품고 있으면 같은 열로 본다('이슈 내용' ⊃ '내용', '진행 상태' ⊃ '상태'). 워드 양식에도 적용된다.

**새 프로젝트를 만든다.** 지금까지는 설정(`ripple-spec`)이 준비된 폴더만 열 수 있었다. 이제 화면 왼쪽 프로젝트 메뉴의 **새 프로젝트 만들기**(폴더·이름·소스 폴더·계약 방식)나 명령으로 만든다.

```bash
java -jar bin/ripple.jar init <프로젝트 폴더> --name "프로젝트 이름" --source <소스 폴더> [--contract FIXED|CHANGE_ORDER]
```

- 기본 분석 설정을 놓고(프로그램에 실려 있다), 소스 폴더에서 자바·SQL 매퍼·화면 템플릿·DDL·공통코드 위치를 찾아 `project.yaml` 에 적는다. 소스는 복사하지 않고 경로만 적는다.
- **기준 산출물은 만들어 내지 않는다.** 요구사항·화면·프로그램 목록·테이블 정의·테스트 케이스·추적표를 넣을 자리(`artifacts/`)만 적고, 무엇이 아직 없는지 목록으로 돌려준다. 없는 동안에는 소스만으로 분석하고 요구사항·화면·프로그램 번호는 `[확인 필요]`로 남는다.
- 단가·공수 기준·위험 규칙은 기본값이다. 그 프로젝트의 계약 기준으로 고쳐야 한다고 같이 알린다. (단가·공수 기준은 화면의 '단가·공수 기준' 메뉴에서 고친다.)
- 플러그인으로 설치한 뒤 준비 안 된 폴더에서 열면 안내에 이 명령이 나온다.

확인한 것: 테스트 136건 통과. 실제 프로젝트(Spring Boot)의 변경요청 하나로 10종을 엑셀·워드·마크다운으로 뽑아 워드에서 열었고, 엑셀로 만든 서식 있는 템플릿(병합·색·수식·결재란)에 채운 결과를 엑셀에서 열어 값·서식·밀린 줄을 확인했다. 새 프로젝트는 명령과 화면 양쪽에서 만들어 그 프로젝트에서 요청서 초안과 분석 시작까지 확인했다.
확인하지 못한 것: 새로 만든 프로젝트에서 AI 가 분석을 끝까지 마치는 것(시작까지만 확인), 다른 회사의 실제 엑셀 양식, 10종을 실제 사업 문서로 써 본 것.

#### 0.5.0 — 플러그인으로 설치한다

0.4.0 까지는 AI 도구에서 쓰려면 MCP 서버를 직접 등록하고 스킬 파일을 직접 복사해야 했다. 0.5.0 은 이 저장소가 그대로 **Claude Code 플러그인**이다. 설치 한 번에 다음이 같이 들어온다.

| 들어오는 것 | 내용 |
|---|---|
| MCP 서버 `ripple` | 분석 하네스의 도구 17개. API 키 없이 AI 도구가 리플을 부른다 |
| 스킬 `ripple-cr-analysis` | 변경요청 영향도 분석 절차 |
| 스킬 `ripple-deliverables` | 산출물·화면 시험·연계 갱신 절차 |
| 스킬 `webapp-testing` | 화면 시험 보조 |

- **프로젝트 폴더를 자동으로 찾는다.** 열려 있는 폴더에서 위로 올라가며 `ripple-spec` 을 찾는다. 다른 폴더를 쓰려면 환경변수 `RIPPLE_ROOT` 에 경로를 넣는다.
- **준비 안 된 폴더에서는 분석하지 않는다.** 서버가 죽는 대신 `ripple_setup_help` 도구 하나만 내주고, 무엇이 없는지와 준비 방법을 알려 준다.
- **API 키 방식은 그대로 남아 있다.** `ripple api` 명령과 화면의 API 실행은 `ANTHROPIC_API_KEY` 가 있을 때 쓸 수 있다. 플러그인으로 쓰면 필요 없다.
- 한계: Java 17 이상이 PC 에 깔려 있어야 한다. 플러그인은 프로젝트 설정(`ripple-spec`·기준 산출물)을 만들어 주지 않는다. 실행 파일 `bin/ripple.jar` 는 저장소에 올려 두며, 코드를 고친 뒤 `scripts\plugin-jar.bat` 으로 다시 넣어야 한다.

설치 방법은 아래 '플러그인으로 설치'에 있다.

**시연용 플러그인 묶음과는 다르다.** `scripts/make-plugin.py` 가 만드는 묶음(쓰는 방법 ④, `Claude플러그인_설치.bat`)은 가상 샘플 프로젝트와 Java 를 같이 넣어 어느 폴더에서든 샘플을 분석한다. 이 저장소 플러그인은 **열려 있는 실제 프로젝트**를 분석한다. 둘 다 이름이 `ripple` 이라 한 PC 에 같이 설치하지 않는다.

#### 0.4.0 — 요구사항이 바뀌면 엮인 산출물을 같이 맞춘다 (연계 갱신)

0.3.0 은 산출물을 하나씩 만들 수 있었지만, **요구사항이 바뀌어 다시 분석하면 이전 분석으로 만든 설계·시험이 옛 분석 번호에 묶인 채 남았다.** 무엇이 낡았는지 알려 주지 않았다. 0.4.0 은 같은 변경요청의 이전 분석과 새 분석을 비교해, 엮인 산출물을 범위를 골라 새 분석에 맞춘다.

| 범위 | 하는 일 | 하지 않는 일 |
|---|---|---|
| 문서 (`docs`) | 새 분석으로 산출물 문서를 다시 만들어 저장한다. 이전과 내용이 달라진 문서를 알려 준다 | 프로젝트 기준 산출물 원본(요구사항 정의서·화면설계서 등)은 고치지 않는다 — 담당자가 고칠 항목 번호를 알려 준다 |
| 설계 (`design`) | 대상과 바꿀 내용이 그대로인 설계만 이어받는다. 올릴 때와 같은 검사를 다시 받는다 | 바꿀 내용이 달라진 설계, 대상이 사라진 설계는 이어받지 않는다 — 다시 써야 한다 |
| 시험 (`tests`) | 이전 시험 스크립트를 이어받고 새 시험 항목 번호를 맨 위에 적어 준다 | **시험 결과와 캡처는 이어받지 않는다** — 기대 결과가 바뀌었을 수 있어 다시 시험해야 한다 |

- **먼저 계획, 그다음 적용.** `ripple relink <새 분석 번호>` 는 무엇이 달라졌고 범위마다 무엇을 하게 되는지만 보여 준다. `--scope docs,design --apply` 를 붙여야 바뀐다.
- **화면:** 분석 상세의 산출물 탭 맨 위에 '연계 갱신' 카드가 나온다 (이전 분석이 있을 때만). 범위를 체크해 고르고 갱신한다.
- **AI 도구(스킬·MCP)로 시킬 때:** 계획을 사용자에게 보여 주고 **범위를 물은 뒤에만** 적용한다. "관련 문서 다 고쳐줘"라고 해도 이 순서를 건너뛰지 않는다 — 산출물 스킬 지침에 들어 있다.
- 한계: 이전 분석은 같은 CR 번호의 바로 앞 분석 하나만 본다. 승인서는 다시 승인받아야 한다고 알릴 뿐이다.

**0.4.0 에서 생긴 명령:** `relink`

#### 0.3.0 — CR 분석기에서 CR 산출물 작업대로

0.2.0 까지의 리플은 **변경요청 하나의 영향도 분석서를 만드는 도구**였다. 0.3.0 은 그 분석을 출발점으로 **CR 하나를 처리하면서 나오는 산출물**까지 다룬다. 분석 엔진(10단계·게이트·근거 수준)은 그대로다.

| | 0.2.0 | 0.3.0 |
|---|---|---|
| 다루는 범위 | 요청 → 영향도 분석서 · 고객 보고서 | 요청 → 분석 → 설계 → 테스트 → 이행 산출물 |
| 나오는 문서 | 영향도 분석서, 고객 보고서 | + CR 요구사항 정의서, 분석설계서, 테스트 시나리오, 단위·통합 테스트 결과서, 전환계획서 |
| 양식 | 리플 양식 고정 | 회사 템플릿(워드·엑셀)을 프로젝트에 등록해 그 템플릿으로 |
| 테스트 | 시험 항목을 분석서에 나열 | 실제 화면 시험(Playwright) → STEP 별 실행 화면·요청·응답 캡처 → 결과서 |
| 시키는 방법 | 분석 스킬 하나 | + 산출물 스킬 — "요구사항 정의서 만들어줘", "단위 테스트 해줘" |
| 화면 | 분석 상세 5개 탭 | + **산출물** 탭(단계별 22종의 상태), **테스트** 탭, 템플릿 올리기, 프로젝트 전환 |
| 프로젝트 | 실행할 때 폴더 하나 고정 | 화면에서 프로젝트 폴더를 바꿔 가며 |

**화면의 산출물 탭은 못 만드는 것도 그대로 보여 준다.** 22종 가운데 지금 받을 수 있는 것은 8종(문서 5종 + 화면에 있는 3종)이고, 사람이 서명하는 것 3종(승인서·UAT·검수 확인서)은 만들지 않으며, 나머지 11종(요구사항 추적표, 프로그램 변경 목록, 가동보고서, 완료·중간 보고서 등)은 아직 못 만든다. *(0.6.0 에서 이 가운데 10종을 만들게 됐다 — 위 0.6.0 항목)*

**달라지지 않은 원칙**

- 분석 결과에 있는 값만 옮긴다. 산출물을 만들 때 AI 를 다시 부르지 않는다.
- 모르는 칸은 `[확인 필요]`, 일이 끝나야 아는 칸은 `[수행 후 기재]` 로 남긴다.
- 리플은 시험을 하지 않는다. 시험 기록을 검사할 뿐이다 — 분석과 이어지지 않는 기록, 캡처 없는 성공은 받지 않는다.
- 단위·통합 테스트는 변경요청 분석과 별개의 일이다. 구현이 끝나 앱이 떠 있어야 하고, AI 가 적은 테스트케이스는 사람이 한 번 봐야 한다.

**0.3.0 에서 생긴 명령:** `deliverable` · `design` · `template` · `fill` · `layout-from` · `test-script` · `test-kit` · `evidence` · `usage`

### 프로젝트 산출물 만들기

분석이 끝난 변경요청에서 프로젝트 산출물 초안을 만든다. **분석 결과에 있는 값만 옮기고 AI 를 다시 부르지 않는다** — 같은 분석이면 같은 문서가 나온다. 사람이 정할 칸은 `[확인 필요]`, 해 봐야 아는 칸은 `[수행 후 기재]` 로 남기고 표지에 칸 수를 적는다.

| 산출물 | 분석 결과에서 채우는 것 | 밖에서 받아 검사한 뒤 넣는 것 |
|---|---|---|
| **CR 요구사항 정의서** | 요청·판정·사유, 관련 요구사항 ID 와 기준선 원문, 인용의 원문 대조 결과, 확인 요청 사항, AI 가 낸 바꾼 문장(제안 표시) | — |
| **분석설계서** | 변경 대상·근거·근거 수준, **현행 코드 발췌**(근거 줄 주변을 소스에서 그대로), 화면 항목·테이블 컬럼, 고치지 않는 곳과 사유, 개선 의견, 연결된 시험 번호 | **설계 내용**(지금 동작 → 바꿀 내용) — 분석에 없는 대상, 없는 파일·줄을 가리킨 근거는 거부 |
| **전환계획서** | 단계별 일정과 근거, 서버별 작업 방식·순서·서비스 중단, 겹치는 배치·연계, 과거 장애 교훈, 따를 절차서, 반영 후 확인할 회귀 시험 | — |
| **테스트 시나리오** | 고칠 곳마다 단위 시험(기대 결과 포함), 고쳐 쓸 TC, 회귀 TC, 연계·배치·재발 방지 확인 | — |
| **테스트 결과서** | 테스트 시나리오 전부 | **시험 결과와 화면 캡처** — 모르는 시험 번호, 그림이 아닌 파일은 거부. 양식이 캡처를 요구하면 캡처 없는 통과도 거부 |

```bash
# 산출물 초안 — 엑셀·워드·한글(.hwpx)·PDF·마크다운 (대시보드 분석 상세의 '산출물' 탭에서도 내려받는다)
java -jar ripple-core/target/ripple.jar deliverable <분석 번호> --format all --out 폴더

# 분석설계서의 설계 칸 채우기 — 설계를 써서 올리면 검사 후 싣는다
java -jar ripple-core/target/ripple.jar design <분석 번호> 설계.json

# 화면 시험: Playwright 뼈대 만들기 → (조작·확인을 적고 돌린 뒤) 결과·캡처 올리기 → 테스트 결과서
java -jar ripple-core/target/ripple.jar test-script <분석 번호> --base-url http://시험서버 --out 폴더
java -jar ripple-core/target/ripple.jar evidence <분석 번호> 폴더
java -jar ripple-core/target/ripple.jar deliverable <분석 번호> --type testResult --format docx

# 회사 워드 양식 등록 — 어느 산출물 양식인지 맞춰 보고 이 프로젝트에 기억한다. 그 뒤로는 워드로 뽑으면 그 양식에 채운다
java -jar ripple-core/target/ripple.jar template add 전환계획서_양식.docx
java -jar ripple-core/target/ripple.jar template list

# 회사 양식(워드·엑셀·한글·PDF)에서 양식 설정 초안 뽑기 → deliverables.yaml 에 붙여 넣고 고친다
java -jar ripple-core/target/ripple.jar layout-from 전환계획서_양식.docx --type cutover

# AI 와 주고받은 양 (단계별 글자 수, API 방식은 실제 토큰 수)
java -jar ripple-core/target/ripple.jar usage <분석 번호>
```

- **화면 캡처는 양식이 요구할 때만.** 기본은 성공·실패 결과만 받는다. 양식에 캡처(증적) 칸이 있으면 `deliverables.yaml` 에 `testResult: {capture: required}` 를 두고, 그때는 캡처 없는 통과를 받지 않고 결과서에 캡처를 넣는다. `layout-from` 이 양식을 읽을 때 캡처 칸이 있는지 보고 알아서 적는다.
- **Playwright 뼈대는 화면을 여는 데까지만 적는다.** 무엇을 누르고 무엇을 확인할지는 사람(또는 코딩 에이전트)이 적는다. 적지 않고 돌리면 결과가 '통과'가 아니라 '캡처만'으로 남는다.
- **회사 워드 양식에 직접 채운다.** 양식을 프로젝트에 한 번 등록하면(`template add`) 그 산출물을 워드로 뽑을 때 자동으로 그 양식에 채운다. 표지·로고·결재란·글꼴·표 모양은 그대로 두고, 표는 머리글로, 항목 칸은 이름으로 맞춰 빈 칸만 채운다. 어느 산출물의 양식인지는 파일 이름·제목·구역·표 머리글로 먼저 맞춰 보고, 뚜렷하지 않으면 등록하지 않고 묻는다. 못 맞춘 표는 손대지 않고 알려 준다. 엑셀·한글 양식은 아직 구역·열 구성만 맞춘다(`layout-from`).
- **테스트케이스 블록 양식도 채운다.** 테스트케이스마다 블록을 복사하고 STEP 마다 실행 화면·요청·응답 캡처를 붙이는 결과서 양식은 시험 기록 폴더와 함께 준다(`fill <분석 번호> <양식.docx> --run <시험 기록 폴더>`). 블록과 STEP 을 시험 수만큼 복사해 채우고 요약·목록·판정 표시까지 맞춘다. 분석의 시험 항목과 이어지지 않는 기록, 캡처 없는 성공은 받지 않는다.
- **"○○ 만들어줘"로 시킨다.** [`ripple-deliverables` 스킬](skills/ripple-deliverables/SKILL.md)을 AI 도구(Claude Code 등)에 넣으면 "요구사항 정의서 만들어줘", "단위 테스트 해줘", "이 양식에 채워줘"를 받아 위 명령들을 끝까지 잇는다. 단위 테스트는 앱이 떠 있어야 하고, AI 가 적은 테스트케이스는 사람이 한 번 봐야 한다.
- **실제 프로젝트 한 곳에서 끝까지 돌려 봤다.** Spring Boot + JPA + Thymeleaf 프로젝트에 가상 변경요청을 분석 → 구현 → 화면 시험 4건(캡처) → 테스트 결과서·분석설계서까지. 그 과정에서 드러난 약점(JPA 프로젝트는 고칠 곳 후보가 이름 일치뿐, DDL 파일이 없으면 멈춤)은 0.6.1 에서 고쳤다.
- 가동보고서, 중간·완료 보고서는 아직 만들지 않는다.

### 플러그인으로 설치

Claude Code 에서 두 줄이다. Java 17 이상이 필요하다.

```
/plugin marketplace add yeomyaloo/ripple
/plugin install ripple@ripple
```

저장소를 내려받아 둔 PC 에서는 첫 줄에 폴더 경로를 준다 (`/plugin marketplace add C:\경로\ripple`). 설치한 뒤 준비된 프로젝트 폴더에서 Claude Code 를 열고 "CR-001 영향도 분석해줘", "요구사항 정의서 만들어줘", "단위 테스트 해줘"처럼 시킨다. API 키는 필요 없다.

### 빠른 시작

**저장소를 내려받기만 했다면 Java 17 하나면 된다.** 빌드해 둔 `bin/ripple.jar` 가 저장소에 들어 있다 (Maven·Node 불필요).

```bash
git clone https://github.com/yeomyaloo/ripple.git
cd ripple
java -jar bin/ripple.jar verify --root .     # "검증 통과" 가 나오면 준비 끝
java -jar bin/ripple.jar dashboard           # http://127.0.0.1:8787 → CR 목록의 '시연 데이터 채우기'
```

- 명령은 **저장소 폴더 안에서** 친다. 다른 곳에서 치려면 `--root <저장소 경로>` 를 붙인다 (`--root` 가 없으면 지금 폴더를 프로젝트로 본다).
- 결과물(분석·보고서·산출물)은 `work/` 에 쌓인다. 다른 곳에 두려면 `--work <폴더>`.
- 내 소스를 분석하려면 [새 프로젝트에서 처음부터 끝까지 쓰는 순서](#새-프로젝트에서-처음부터-끝까지-쓰는-순서) — `init` 으로 설정 폴더를 따로 만든다. 저장소 폴더 자체는 가상 샘플 프로젝트다.
- 아래의 `ripple-core/target/ripple.jar` 는 직접 빌드한 파일이다. 빌드하지 않았으면 그 자리에 `bin/ripple.jar` 를 쓰면 된다 (같은 버전).

코드를 고쳤을 때만 빌드한다:

```bash
# 1) 빌드 (JDK 17+, Maven) — 화면까지 jar 하나에 들어간다 (Node 불필요)
cd ripple-core && mvn package && cd ..

# 2) 전체 검증 — "검증 통과" 와 지표 출력
java -jar ripple-core/target/ripple.jar verify --root .

# 3) 대시보드 — http://localhost:8787 (Windows: scripts\dashboard.bat 더블클릭)
#    Java 설치 없이: scripts\build-runtime.bat 로 runtime\(필요한 Java만 53MB)을 만들어 함께 넘기면 받는 사람은 설치 없이 실행
java -jar ripple-core/target/ripple.jar dashboard

# 4) 정답셋 재생 → work/reports/ 에 영향도 분석서
java -jar ripple-core/target/ripple.jar replay CR-001

# 5) 받은 문서(PDF·워드·엑셀·파워포인트·한글 hwp·hwpx·CSV)를 지식 검색에 — 승인해야 검색에 들어간다
java -jar ripple-core/target/ripple.jar ingest sample-docs/contract-2col.pdf
java -jar ripple-core/target/ripple.jar knowledge approve DOC-…     # 또는 대시보드 '지식 문서'

# 6) 채팅 모드 (API 키 없이): .mcp.json.example → .mcp.json 복사 후 Claude 에게 그냥 말하기
#    "골드 위에 VIP 등급 하나 더 생길 건데 어디 바뀌는지 찾아줘"  (CR 번호가 있으면 "CR-003 영향도 분석해줘")
```

<sub>Windows 에서 한글이 깨지면 `chcp 65001` 후 `java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar ...`</sub>

| 실행 모드 | 진입점 | 필요 조건 |
|---|---|---|
| 채팅 | `ripple.jar mcp` (MCP stdio 서버) | Claude 데스크톱 / Claude Code — **API 키 불필요** |
| API | `ripple.jar api CR-001` | 환경변수 `ANTHROPIC_API_KEY` |
| 대시보드 | `ripple.jar dashboard` | JDK 17+ |
| CLI | `sessions`(분석 목록) · `init`(새 프로젝트) · `baseline`(기준 산출물 보기·올리기) · `verify` · `replay` · `validate-cr` · `candidates`(영향 후보) · `manifest`(스펙 지문) · `knowledge` · `ingest`(문서 수집) · `export-skill` · `tool`(도구 하나 호출) · `deliverable`(산출물 초안) · `design`(설계 올리기) · `test-script`(화면 시험 뼈대) · `test-kit`(STEP 별 캡처 3종 시험 도구) · `evidence`(시험 결과·캡처 올리기) · `template`(양식 등록) · `fill`(양식에 채우기) · `layout-from`(양식 읽기) · `relink`(요구사항 변경 시 산출물 연계 갱신) · `usage`(AI 사용량) | JDK 17+ |

모든 모드가 같은 정의 원본(`ripple-spec/`)·같은 엔진·같은 도구 구현을 쓰고, 세션마다 **스펙 지문(specHash)** 을 남겨 같은 스펙으로 동작했음을 증명한다.

### 설계 원칙

- **LLM 은 판단만** — 변경 의도 해석, 영향 대상 선택, 범위 판정, 개선 의견
- **사용자는 프롬프트를 쓰지 않는다** — 자유 문장 → 요청서 초안, 단계 지시문은 하네스가 이번 CR 맥락으로 조립(결정론, 세션에 기록)
- **하네스가 강제** — 단계 순서, 제출 형식, 대상 실존, 근거 `파일:줄` 유효성, 필수 후보 커버리지, 기준선 원문 일치
- **숫자는 규칙으로** — 위험도 13요인, 소요 단위 MD, 역할 배분. 단가·금액은 비워 두고 사람이 확정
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
├─ ripple-core/                Java 17 — 엔진·게이트·정적 분석 그래프·하네스·MCP·API·대시보드 서버·BM25 검색·문서 수집(PDF·오피스·한글)
├─ ripple-web/                 대시보드 화면 (React + TypeScript + Vite) → 빌드 결과는 jar 에 포함
│  └─ ui-test/                 화면 테스트 시나리오 (Playwright)
├─ skills/webapp-testing/      화면 테스트 스킬 (Anthropic 공개 스킬, Apache-2.0)
├─ skills/ripple-cr-analysis/  리플 분석 스킬 (export-skill 로 생성, 손 편집 금지)
├─ knowledge/                  지식 검색 대상 — 과거 CR·용어·회의록·계약·SLA·단가·설계·장애·보안·절차 (가상)
│  └─ ingested/                올린 파일에서 뽑은 문서 (줄마다 원본 위치, 승인해야 검색)
├─ sample-docs/                문서 수집 시험용 가상 파일 17개 — 2단 PDF·암호·스캔본·손상·워드·엑셀·파워포인트·한글(HWP·HWPX)·CSV
├─ sample-project/             가상 "회원·주문 관리" (Spring Boot + MyBatis + Thymeleaf + H2)
├─ sample-infra/               가상 운영 환경 — 구성 목록(서버·구성요소·방화벽·점검 시간) + 설정 파일
├─ sample-artifacts/           요구사항 기준선(비기능 포함) · 화면설계서 · 프로그램목록 · 테이블정의서 · TC · RTM
│                              · 인터페이스 정의서 · 배치 목록 · CR 관리대장 · 타임시트 (xlsx)
├─ cr/                         입력 양식 · 가상 CR 20건(앱 15 + 인프라·보안 5) · 정답셋 · INTENT 가정치
├─ docs/                       설계·하네스·대시보드·RAG·스킬 문서, 분석서 샘플, 화면 테스트 결과, 스크린샷
│  └─ experiment/              실측 원본 결과 30건 + 채점 결과
├─ scripts/                    데이터 생성, 대시보드·화면 테스트·커밋 실행 파일
│  └─ experiment/              실제 AI 실측 도구 — 실험 폴더 준비·지시문·채점
└─ work/                       실행 결과 (git 제외)
```

</details>

<details>
<summary><b>일정</b></summary>

| 주차 | 내용 | 상태 |
|---|---|---|
| 1주차 | 샘플 프로젝트·가상 산출물·가상 CR 15건·정답셋, 하네스 골격, 채팅 모드(MCP) | ✅ |
| 2주차 | 정적 분석 그래프, 필수 후보·근거 유효 게이트, 정합성 점검, 근거 수준, 결정 기록·저널·스킬 생성, 대시보드, 화면 테스트 | ✅ |
| 3주차 | 지식 검색(RAG) — 유사 과거 CR·용어집, 인프라·보안 CR, 현장 문서 연결, **실제 AI 30회 실측 (리플 없음 vs 있음)** | ✅ |
| 4주차 | **문서 수집 — PDF·워드·엑셀·파워포인트·한글(HWP·HWPX)을 올려 지식 검색에 (승인 흐름)**, API 방식 동등성 시험, 설치 없이 실행(Java 포함 실행 묶음), 발표 자료 | ✅ 21/21 완료 |

<sub>접수 때의 계획 일정표다. 3주차 항목은 실제로 2주차(10.30~11.01)에 앞당겨 끝냈고, 계획 밖으로 고객 보고서·문장 접수·정액 계약 맞교환을 더했다. 날짜별 실제 기록은 [submission/DEVLOG_리플_CR먹히조.md](submission/DEVLOG_리플_CR먹히조.md).</sub>

</details>

<details>
<summary><b>가상 데이터 원칙</b></summary>

- 시스템·산출물·CR·요청자·회원은 **모두 가상**이다. 고객사 실명·개인정보·대외비를 넣지 않는다.
- 더미 이메일은 `example.com`, 연락처는 `010-0000-xxxx` 형식의 가상 번호다.
- API 키는 **환경변수로만** 받고 파일에 저장하지 않는다.
- 샘플 프로젝트의 결함(재고 검증 누락, 쿠폰 재사용)과 하드코딩은 분석 실험을 위해 **의도적으로** 넣은 것이다.

</details>
