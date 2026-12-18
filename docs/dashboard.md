# 대시보드

> 메인 [README](../README.md)에서 옮긴 상세 설명.

![개요](screenshots/00-hero-overview.png)

## 실행

```bash
java -jar ripple-core/target/ripple.jar dashboard            # http://localhost:8787 (127.0.0.1 에만 열림)
java -jar ripple-core/target/ripple.jar dashboard --port 9000
java -jar ripple-core/target/ripple.jar dashboard --root <프로젝트 폴더> --work <작업 폴더>
```

빌드하지 않았으면 `ripple-core/target/ripple.jar` 자리에 저장소의 `bin/ripple.jar` 를 쓴다.

- 이 PC 에서만 열린다 (`127.0.0.1`). 다른 PC 에서는 접속되지 않는다.
- **자기 화면에서 온 요청만 받는다.** 다른 사이트가 브라우저를 시켜 보낸 요청, 주소를 바꿔 들어온 요청은 403 으로 막는다. 스크립트로 `/api/` 에 직접 쓰기 요청(POST)을 보내려면 `X-Ripple: 1` 머리말을 붙인다 (읽기 요청은 그대로 된다).
- 분석 폴더에 **읽지 못하는 분석 파일**(비어 있거나 중간에 잘림)이 있으면 요청함 맨 위에 파일 이름을 알린다. 파일은 지우지 않는다.

| 메뉴 | 내용 |
|---|---|
| **요청함** | 급한 순서(분석 중 → 일정 위험 → 위험도 → 고객 확인)로 줄 세운 요청 목록. 한 줄에 비용·위험·공수·운영 반영일·고객 확인·상태. 거르기: 검토 대기·고객 확인 필요·일정 위험·전체 |
| **CR 목록** | 검색·무상유상·위험도 필터, 상태(검토 전·승인·반려), 보고서 바로가기, 시연 데이터 |
| **새 변경 요청** | 그냥 문장으로 적기 → 요청서 초안 + Claude 붙여넣기 문구 / 엑셀 요청서 업로드 |
| **기준 산출물** | 요구사항 정의서·화면 설계서·프로그램 목록·테이블 정의서·테스트 케이스·추적표 6종의 지금 상태와 소스 대조. 엑셀을 올리면 열 이름으로 맞춰 읽고, 맞지 않으면 사유와 함께 받지 않는다. 다시 올리면 전 파일은 `이전/` 에 남는다 |
| **단가·공수 기준** | 지금 쓰는 단가·단위 공수·역할 비중을 보고 고친다. 걸리는 값이 하나라도 있으면 아무것도 쓰지 않고, 고치기 전 파일은 작업 폴더의 `rules-history/` 에 남는다 |
| **지식 문서** | 계약서·요구사항 정의서·회의록·절차서를 PDF·워드·엑셀·파워포인트·한글(hwp·hwpx)·CSV 그대로 올리기(여러 개 한꺼번에) → 읽기 상태(잘 읽음·확인 필요·스캔본·암호·지원 안 함 + 할 일) → **뽑힌 내용 보기**(줄마다 원본 쪽·시트·슬라이드) → **검색에 넣기**(승인) → **검색해 보기**(원문 인용 + 원본 위치). 원본 받기·빼기 |
| **실제 AI 분석** | Claude 가 리플에 연결해 실제로 낸 분석 기록 — 몇 번 제출했고 무엇이 거부됐는지, 리플이 있을 때와 없을 때 비교 |
| 분석 상세 | 맨 위 **결론 한 줄**(비용·예상 공수·운영 반영·위험도·고객 확인) + AI 검사 한 줄. 상태에 따라 버튼 하나(이어서 분석 → 검토·승인 → 고객 보고서). 탭 7개: **요약**(요청·비용 판단·확인할 것·주의할 것) · **고칠 곳**(화면·프로그램·데이터·운영 환경으로 묶음, 연계·배치·장애·보안 공지·같이 고칠 문서) · **비용·일정**(위험 요인·공수·과거 실적·일정·절차) · **산출물**(단계별 목록과 상태, 워드·엑셀·한글·PDF 내려받기, 설계 내용 올리기 — [산출물 만들기](deliverables.md)) · **테스트**(시험 항목·시험 기록·결과서) · **검토·승인** · **기록**(분석 단계·돌려보낸 답·지시문·처리 기록·후보·분석서 원문). 탭마다 PDF·엑셀 내려받기 |
| **고객 보고서** | `#/report/{분석번호}/{summary\|detail}/{영역}` — KPI 8개·차트 3개·본문·승인란, 요약/상세(소스·근거), 전체/영역별, PDF·엑셀·인쇄. 승인 전은 '초안' 워터마크 |
| 개발자 ▸ 처리 기록 | 접수·AI 답변·반려·계산·승인·파일 출력 기록 (지울 수 없음) |
| 개발자 ▸ 분석 규칙 | 6가지 원칙, 10단계별 자동 검사 항목·도구·AI 지시문, 위험 요인·공수 기준표 |
| 개발자 ▸ 품질 지표 | 리플 정확도(정답셋 비교)를 쉬운 말로 — 놓치지 않은 비율, '꼭 고쳐야 함' 적중률 등 |

### 출력 (PDF·엑셀)

- PDF: PC 에 이미 있는 Edge·Chrome 을 화면 없이 띄워 보고서 화면(KPI 차트 포함)을 그대로 A4 로 인쇄 — 설치할 것 없음. 브라우저를 못 찾으면 인쇄 창(PDF 로 저장)으로 대신하고, 경로는 환경변수 `RIPPLE_BROWSER` 로 지정 가능
- 엑셀: 외부 라이브러리 없이 직접 작성 — 요약(KPI)·영향 범위(+ 운영 환경)·무상유상·위험도·공수금액·작업 일정·고칠 문서·확인 요청·개선 제안 시트. 탭별 내려받기는 요약 + 해당 시트
- 파일 이름: `CR-001_영향도분석[_영역]_{초안|확정|반려}[_상세].pdf|xlsx`, 출력 기록은 처리 기록에 남음
- 지식 문서 API: `GET /api/knowledge` · `GET /api/knowledge/doc?id=` · `GET /api/knowledge/search?q=&type=` · `POST /api/knowledge/ingest?name=&type=&approve=1` (본문 = 파일) · `POST /api/knowledge/status?id=&status=approved|draft` · `POST /api/knowledge/remove?id=` · `GET /api/knowledge/original?id=`
- API: `POST /api/review?id=` · `GET /api/client-report?id=&detail=` · `GET /api/export/{pdf|xlsx}?id=&detail=&section=` · `GET /api/export/log?id=`

화면 소스는 `ripple-web/`(React + TypeScript + Vite)이고, 빌드 결과가 `ripple-core/src/main/resources/web/` 에 들어가 jar 에 포함된다.
그래서 **Node 없이 `java -jar` 하나로** 화면까지 뜬다. 화면을 고칠 때만 Node 가 필요하다.

```bash
cd ripple-web
npm install
npm run dev     # http://localhost:5173 — /api 는 8787 의 ripple.jar dashboard 로 프록시
npm run build   # → ripple-core/src/main/resources/web/ (커밋 대상) → ripple-core 다시 mvn package
```

Windows 에서는 `scripts\setup-and-push.bat` 으로 빌드 → 검증 → 커밋 → push 를 한 번에 할 수 있다.


## 화면 테스트

[`webapp-testing` 스킬](../skills/webapp-testing/SKILL.md)(Anthropic 공개 스킬, Playwright)로 화면을 자동 점검하고 스크린샷을 만든다.

```bash
pip install playwright && python -m playwright install chromium   # 처음 한 번
python ripple-web/ui-test/run_ui_test.py                          # Windows: scripts\ui-test.bat
```

- 임시 작업 폴더에 정답셋 20건을 재생해 데이터를 만들고 → `with_server.py` 로 대시보드를 띄운 뒤 → `ui_checks.py` 가 65개 시나리오를 실행 (요청함·CR 목록·분석 상세 7개 탭·고객 보고서·인프라·새 변경 요청·기준 산출물·지식 문서·프로젝트·실제 AI 분석·모바일)
- 결과: [`docs/ui-test/ui-test-report.md`](ui-test/ui-test-report.md) · 스크린샷 [`docs/screenshots/`](screenshots/)
- 화면 테스트가 실제로 잡은 결함: 모바일에서 '하네스 지침' 화면 가로 넘침(인라인 grid 폭이 모바일 1열 규칙을 덮음) → 수정 후 24/24 통과
