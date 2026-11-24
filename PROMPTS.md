# 리플 프롬프트 모음 · Ripple prompt sheet

복사해서 그대로 쓰는 문장 모음입니다. 리플이 연결된 채팅(방법 ③ Claude Code, ④ 플러그인, ⑤ Claude 데스크톱 앱)에 붙여 넣으면 됩니다.
"리플로"라는 말을 넣으면 AI가 리플을 확실히 씁니다. 명령어를 외울 필요는 없습니다.

Copy-paste prompts for every way of running Ripple. Paste them into a chat that has Ripple connected (Claude Code, the Claude Code plugin, or Claude Desktop). Prompts are in Korean because the sample project and documents are Korean; they work as written.

---

## 0. 한 번에 세팅하는 프롬프트 · One-shot setup prompt

**이것 하나만 붙여 넣으면 리플이 내 Claude Code에 연결됩니다.** bat 파일을 쓰지 않아도 됩니다.

1. 압축을 모두 풉니다.
2. 압축을 푼 폴더(`00_먼저_읽어주세요.txt`가 보이는 곳)에서 Claude Code를 엽니다. 주소창에 `cmd` 를 치고 Enter → `claude` 입력.
3. 아래 상자 전체를 복사해 붙여 넣고 Enter. Claude가 명령을 실행해도 되냐고 물으면 Yes.

```
지금 열린 폴더(압축을 푼 리플 실행검증 폴더)에 있는 리플(Ripple)을 이 PC의 Claude Code에서 바로 쓸 수 있게 한 번에 세팅해 줘. 아래 순서대로 하고, 단계마다 결과를 한 줄로 알려 줘. 경로는 이 폴더 안 ripple 폴더의 실제 절대 경로를 써 줘.

1. 확인: ripple\runtime\bin\java.exe 와 ripple\ripple-core\target\ripple.jar 가 있는지 본다. 없으면 멈추고 "압축을 모두 풀었는지 확인해 주세요"라고 알려 줘.
2. 점검: ripple 폴더에서 runtime\bin\java.exe -Dfile.encoding=UTF-8 -jar ripple-core\target\ripple.jar verify --root . 를 실행하고, 마지막에 '검증 통과'가 나오는지 확인해 줘.
3. 연결: 리플을 Claude Code 플러그인으로 설치해 줘.
   claude plugin marketplace add "<ripple 폴더 절대 경로>"
   claude plugin install ripple@ripple
   이미 있다고 나오면 그대로 두면 돼. 플러그인 설치가 안 되면 대신 이렇게 등록해 줘:
   claude mcp add --scope user ripple -- "<ripple 폴더>\runtime\bin\java.exe" -Dfile.encoding=UTF-8 -jar "<ripple 폴더>\ripple-core\target\ripple.jar" mcp --root "<ripple 폴더>"
4. 확인: claude mcp list 를 실행해 ripple 이 Connected 로 나오는지 본다.
5. 마무리: "Claude Code를 닫았다가 다시 열면 리플 도구가 보입니다. 다시 연 뒤 '리플 화면 켜 줘', '리플로 CR-001 분석해 줘'라고 말하세요"라고 알려 줘.
```

4. Claude Code를 닫고(`/exit`) 다시 `claude` 로 엽니다. 이제 어느 폴더에서 열어도 리플을 씁니다.
5. 첫 문장:
```
리플 화면 켜 줘. 그다음 리플로 CR-001 분석해 줘. 단계가 끝날 때마다 한 줄로 알려 줘.
```

- 지우고 싶으면: `claude plugin uninstall ripple@ripple` (또는 `claude mcp remove ripple --scope user`)
- Claude 데스크톱 앱은 명령을 실행하지 못해서 이 방법 대신 `Claude데스크톱_연결.bat` 을 씁니다.
- bat으로 하고 싶으면: `AI분석_시작.bat`(Claude Code) · `Claude플러그인_설치.bat`(플러그인) · `Claude데스크톱_연결.bat`(데스크톱 앱). 그림 안내는 `03_실행방법` PDF.

**English:** unzip, open Claude Code in the unzipped folder, paste the box above. Claude checks the bundled Java and `ripple.jar`, runs the self-check, installs the `ripple` folder as a Claude Code plugin (falls back to `claude mcp add --scope user`), and confirms it is connected. Restart Claude Code and say "리플로 CR-001 분석해 줘".

---

아래는 연결한 뒤 채팅에서 쓰는 문장입니다. (Below: prompts to use once Ripple is connected.)

---

## 1. 연결 확인 · Check the connection

```
리플 도구 목록 보여 줘
```
17개가 나오면 정상입니다. (If you see 17 tools, Ripple is connected.)

```
리플 화면 켜 줘
```
브라우저에 리플 화면(http://127.0.0.1:8787~)이 열립니다. 분석 진행이 여기서 2초마다 보입니다.

---

## 2. 분석 시작 · Start an analysis

**준비된 변경요청 번호로** (CR-001 ~ CR-020)
```
리플로 CR-001 분석해 줘
```

**정식으로 — 단계마다 알려 주며 끝까지** (`AI분석_시작.bat`이 미리 넣어 주는 문장)
```
리플 화면 켜 줘. 그다음 리플로 CR-001 변경요청의 영향도를 분석해 줘. 단계가 끝날 때마다 한 줄로 알려 줘.
```

**번호 없이 고객이 한 말 그대로** — 리플이 요청서 초안을 만들고 비어 있는 칸은 확인할 사항으로 남깁니다
```
리플로 분석해 줘: 장바구니에 담아 둔 상품 가격이 내려가면 회원에게 알림 메일을 보내 주세요
```
```
골드 위에 VIP 등급 하나 더 생길 건데 어디 바뀌는지 리플로 찾아 줘
```

**가장 확실한 문장** — 다른 AI 도구나 연결이 헷갈릴 때 (화면의 'Claude에 붙여넣기' 버튼이 주는 문장과 같음)
```
리플(ripple MCP)로 아래 변경 요청의 영향도를 분석해 줘.

CR 번호: CR-001 → ripple_start_session(crId="CR-001")

각 단계 instruction 을 따라 ripple_submit 으로 제출하고, 거부되면 사유대로 고쳐 다시 내. 끝나면 ripple_get_report 로 분석서를 받아 영향 범위·계약 범위·위험도·참고 소요·확인 필요 사항을 요약해 줘.
```
번호가 없으면 둘째 줄을 `요청: (고객 문장) → ripple_start_session(request=위 문장 그대로)` 로 바꿉니다.

**중간에 끊긴 분석 이어서** — 세션 번호는 화면 분석 상세 맨 위 '분석 이어서 하기'에 있습니다
```
리플(ripple MCP) 세션 CR-001-20261123-230210-538 을 이어서 분석해 줘. ripple_get_status(sessionId="CR-001-20261123-230210-538") 의 instruction 대로 단계별 ripple_submit 하고, 거부되면 사유대로 고쳐 다시 내. 끝나면 ripple_get_report 로 분석서를 받아 요약해 줘.
```

---

## 3. 결과 묻기 · Ask about the result

```
그래서 돈 더 받아야 해? 며칠 걸려?
```
```
고칠 곳 목록만 파일·줄 번호로 보여 줘
```
```
고객에게 확인해야 할 것만 정리해 줘
```
```
리플에서 CR-001 분석서 보여 줘
```
```
위험도가 왜 '상'인지 위험 요인별로 설명해 줘
```

검토·승인과 고객 보고서(PDF·엑셀)는 화면에서 합니다: 분석 상세 → '검토·승인' 탭.

---

## 4. 사내 문서로 근거 찾기 · Search internal documents

```
리플 지식 문서에서 '개인정보 전화번호' 관련 조항 찾아서 원문이랑 위치 알려 줘
```
```
리플 지식 문서에서 정액 계약 범위와 추가 비용 기준 찾아 줘
```
```
결제 관련 과거 장애 있었는지 리플 문서에서 찾아 줘
```
```
리플로 CR-005 분석해 줘. 근거는 지식 문서 원문 그대로 달아 줘
```

승인된 문서만 검색됩니다. 새 문서(PDF·워드·엑셀·한글)는 화면 왼쪽 '지식 문서'에서 올리고 '승인'합니다.

---

## 5. 같은 결과가 나오는지 · Check consistency

같은 요청을 여러 번 시켜 보고, 무상·유상 판정과 고칠 곳이 같은지 화면 '실제 AI 분석' 맨 위의 비교와 견주어 봅니다.
```
리플로 CR-007 분석해 줘
```
```
방금 분석과 이전 분석의 무상·유상 판정, 위험도, 고칠 곳 목록이 같은지 비교해 줘
```

---

## 6. 인프라·보안 요청 · Infrastructure and security

```
리플로 CR-016 분석해 줘. 서비스가 멈추는지, 어느 서버를 어떤 순서로 작업하는지도 알려 줘
```
```
리플로 CR-019 분석해 줘. 앱도 다시 빌드해야 하는지 알려 줘
```
```
리플로 분석해 줘: 연말 행사 때문에 운영 WAS를 두 대 더 늘려 주세요
```

---

## 7. 방법별 입력 · Per-method input

| 방법 | 어디에 무엇을 |
|---|---|
| ③ Claude Code (`AI분석_시작.bat`) | 2번의 '정식으로' 문장이 미리 들어갑니다. 다른 요청은 같은 창에 1~6번 문장을 이어서 입력 |
| ④ 플러그인 (`Claude플러그인_설치.bat`) | 어느 폴더에서 Claude Code를 열어도 1~6번 문장을 그대로 |
| ⑤ Claude 데스크톱 앱 (`Claude데스크톱_연결.bat`) | 앱을 트레이까지 끄고 다시 켠 뒤 1~6번 문장을 그대로 |
| ⑥ API 자동 (`API분석_실행.bat`) | '요청:' 칸에 `CR-001` 또는 고객 문장 한 줄. 리플이 AI를 직접 불러 끝까지 분석 |
| ⑦ 명령줄 (ripple 폴더에서) | 아래 명령. 결과는 JSON |

```bat
chcp 65001
runtime\bin\java.exe -jar ripple-core\target\ripple.jar tool ripple_list_crs "{}" --root . --work work-cli
runtime\bin\java.exe -jar ripple-core\target\ripple.jar tool ripple_search_docs "{\"query\":\"전화번호 개인정보\",\"k\":3}" --root . --work work-cli
runtime\bin\java.exe -jar ripple-core\target\ripple.jar api CR-001 --root .
```
(명령 프롬프트에서 한글이 깨지지 않게 `chcp 65001` 을 먼저 칩니다. `api` 는 환경변수 `ANTHROPIC_API_KEY` 가 필요합니다. `--work` 폴더에 세션이 남아 다음 호출로 이어집니다. 다른 언어에서 부르는 예제는 [examples/](examples/).)

---

## 8. 다른 AI 도구에 연결할 때 · Connecting another AI tool

MCP를 지원하는 도구라면 아래를 서버로 등록합니다 (경로는 압축을 푼 위치로).

```json
{
  "mcpServers": {
    "ripple": {
      "command": "C:/압축푼폴더/ripple/runtime/bin/java.exe",
      "args": ["-Dfile.encoding=UTF-8", "-jar", "C:/압축푼폴더/ripple/ripple-core/target/ripple.jar", "mcp", "--root", "C:/압축푼폴더/ripple"]
    }
  }
}
```

도구가 시스템 지시를 따로 받는다면 아래를 넣습니다. 리플 MCP 서버가 연결될 때 자동으로 보내는 지시와 같습니다.

```
Ripple(리플)은 변경요청(CR) 영향도 분석 하네스입니다.
- 사용자가 기능·화면·코드값·정책값을 바꾸고 싶다고 말하거나 '어디가 바뀌는지', '영향 범위', '공수', '유상인지' 를 물으면 리플을 쓰세요.
- CR 번호(CR-001 형식)가 있으면 ripple_start_session(crId), 없으면 사용자 문장 그대로 ripple_start_session(request) — 하네스가 요청서 초안을 만듭니다.
- 분석을 시작할 때 ripple_open_dashboard 를 한 번 불러 화면 주소를 사용자에게 알려 주세요. 진행이 화면에 실시간으로 보입니다. 사용자가 '화면 켜 줘'라고 해도 이 도구를 부릅니다.
- 이후 각 응답의 instruction 대로 단계별 ripple_submit. instruction 에는 이번 CR 에 맞춘 후보·요구사항 원문·과거 사례가 이미 들어 있습니다.
- 거부되면 사유를 읽고 고쳐 다시 제출. 근거 없는 내용은 지어내지 말고 [확인 필요] 로 남기세요.
- 끝나면 ripple_get_report 로 분석서를 받아 사용자에게 요약해 주세요.
```

---

## 9. 막힐 때 · Troubleshooting

| 증상 | 이렇게 |
|---|---|
| AI가 리플을 안 쓰고 혼자 답함 | 문장에 "리플로"를 넣거나 2번의 '가장 확실한 문장'을 씁니다 |
| "리플 도구가 없다"고 함 | 연결 bat을 다시 실행하고 Claude를 껐다 켭니다 |
| 도구를 써도 되냐고 계속 물음 | Yes (bat·플러그인으로 연결했으면 대부분 미리 허용됨) |
| 화면이 안 바뀜 | "리플 화면 켜 줘"로 주소를 다시 받고, 요청함의 '분석 중' 줄을 누릅니다 |
| 거부가 반복됨 | 정상 동작입니다. AI가 사유를 읽고 고칩니다. 세 번 넘게 같은 사유면 "거부 사유를 다시 읽고 원문 그대로 고쳐서 내" |

## 변경요청 20건 · The 20 sample CRs

| 번호 | 요청 | 번호 | 요청 |
|---|---|---|---|
| CR-001 | VIP 등급 만들어 주세요 | CR-011 | 전화번호로 회원 찾기 |
| CR-002 | 회원 목록에 전화번호도 보여 주세요 | CR-012 | 배송 목록에 주문자 이름 표시 |
| CR-003 | 주문 취소 기간을 2주로 늘려 주세요 | CR-013 | 주문 목록 한 번에 더 많이, 금액순 정렬 |
| CR-004 | 정기배송 주문 기능 추가 | CR-014 | 무료배송 기준 3만원으로 낮춰 주세요 |
| CR-005 | 카카오페이 결제 추가 요청 | CR-015 | 골드 기준 상향 + 등급 변경 이력 |
| CR-006 | 재고가 없는데 주문이 들어가요 | CR-016 | 톰캣 원격 코드 실행 취약점 긴급 조치 |
| CR-007 | 중요 공지를 맨 위에 고정하고 싶어요 | CR-017 | SSL 인증서 갱신하고 옛날 TLS 막아 주세요 |
| CR-008 | 1회용 쿠폰이 계속 써져요 | CR-018 | 결제대행사 새 승인 서버 IP 허용 요청 |
| CR-009 | 회원 목록 엑셀로 받고 싶어요 | CR-019 | 운영 DB MySQL 8.0 업그레이드 |
| CR-010 | 로그인 기록을 6개월 보관 | CR-020 | 연말 프로모션 대비 운영 WAS 증설 |

모든 요청과 데이터는 가상입니다. (All requests and data are synthetic.)
