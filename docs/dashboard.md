# 대시보드

> 메인 [README](../README.md)에서 옮긴 상세 설명.

![개요](screenshots/00-hero-overview.png)

## 실행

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


## 화면 테스트

[`webapp-testing` 스킬](../skills/webapp-testing/SKILL.md)(Anthropic 공개 스킬, Playwright)로 화면 6종을 자동 점검하고 스크린샷을 만든다.

```bash
pip install playwright && python -m playwright install chromium   # 처음 한 번
python ripple-web/ui-test/run_ui_test.py                          # Windows: scripts\ui-test.bat
```

- 임시 작업 폴더에 정답셋 15건을 재생해 데이터를 만들고 → `with_server.py` 로 대시보드를 띄운 뒤 → `ui_checks.py` 가 24개 시나리오를 실행
- 결과: [`docs/ui-test/ui-test-report.md`](ui-test/ui-test-report.md) · 스크린샷 [`docs/screenshots/`](screenshots/)
- 화면 테스트가 실제로 잡은 결함: 모바일에서 '하네스 지침' 화면 가로 넘침(인라인 grid 폭이 모바일 1열 규칙을 덮음) → 수정 후 24/24 통과
