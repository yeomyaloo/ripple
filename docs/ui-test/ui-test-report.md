# 화면 테스트 결과

> 2026-10-30 21:59 · Playwright 1.63.0 · 헤드리스 Chromium · 16.8초
> 도구: [`webapp-testing` 스킬](../../skills/webapp-testing/SKILL.md) (`with_server.py` 로 서버 실행) + [`ripple-web/ui-test/`](../../ripple-web/ui-test/)

## 요약: **26 / 26 통과** ✅

| 영역 | 점검 | 결과 |
|---|---|---|
| 개요 | 1건 | 1/1 ✅ |
| CR 목록 | 3건 | 3/3 ✅ |
| 세션 상세 | 9건 | 9/9 ✅ |
| 하네스 기록 | 1건 | 1/1 ✅ |
| 하네스 지침 | 1건 | 1/1 ✅ |
| CR 접수 | 3건 | 3/3 ✅ |
| 공통 | 3건 | 3/3 ✅ |
| 모바일 | 5건 | 5/5 ✅ |

## 상세

| ID | 영역 | 시나리오 | 결과 | 확인 내용 |
|---|---|---|---|---|
| UI-01 | 개요 | 지표 카드·차트·CR별 정확도 표시 | PASS | 지표 카드·차트 표시, 세션 링크 15개 |
| UI-02 | CR 목록 | CR 15건 목록 표시 | PASS | CR 15건 |
| UI-03 | CR 목록 | 번호 검색 | PASS | CR-005 검색 → 1건 |
| UI-04 | CR 목록 | 위험도 필터 | PASS | 위험도 상 4건만 표시 |
| UI-05 | 세션 상세 | 목록 행 클릭 → 세션 상세 이동 | PASS | /session/CR-001-20261030-215851-736 |
| UI-06a | 세션 상세 | 탭 '영향 범위' | PASS | 본문 4855자 |
| UI-06b | 세션 상세 | 탭 '계약 범위' | PASS | 본문 1024자 |
| UI-06c | 세션 상세 | 탭 '위험도·소요' | PASS | 본문 2319자 |
| UI-06d | 세션 상세 | 탭 '산출물' | PASS | 본문 1071자 |
| UI-06e | 세션 상세 | 탭 '정합성·확인' | PASS | 본문 915자 |
| UI-06f | 세션 상세 | 탭 '하네스 기록' | PASS | 본문 1769자 |
| UI-06g | 세션 상세 | 탭 '분석서' | PASS | 본문 5230자 |
| UI-06h | 세션 상세 | 유사 과거 CR 실적(PRECEDENT) 카드 | PASS | 유사 과거 CR 1건 · 실적 vs 참고 범위 표시 |
| UI-07 | 하네스 기록 | 결정 기록 표·필터 | PASS | 기록 150행 중 하네스 계산 75행 필터 |
| UI-08 | 하네스 지침 | 단계별 지침 전환 | PASS | 10단계 버튼 → TRACE 지침·게이트·도구 표시 |
| UI-09a | CR 접수 | 자유 문장 접수 → 초안·세션·복사 문구 | PASS | 자유 문장 → 요청서 초안 CR-9xx + 붙여넣기 문구 + 맥락 조립 지시문(MemberGrade) |
| UI-09 | CR 접수 | 정상 요청서 업로드 → 검증 통과 | PASS | CR-001.xlsx → 양식 검증 통과 |
| UI-10 | CR 접수 | 잘못된 요청서 → 오류 사유 표시 | PASS | 필수 칸 빠진 요청서 → 양식 오류 7건 표시 |
| UI-11 | 공통 | 다크 테마 전환 | PASS | 다크 테마 배경 rgb(13, 13, 13) |
| UI-12a | 모바일 | 개요 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-12b | 모바일 | CR 목록 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-12c | 모바일 | 하네스 기록 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-12d | 모바일 | 하네스 지침 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-12e | 모바일 | CR 접수 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-13 | 공통 | 브라우저 콘솔 오류 없음 | PASS | 0건 |
| UI-14 | 공통 | API 실패 응답 없음 | PASS | 0건 |

## 화면 캡처

### 개요 — 첫 화면

![개요 — 첫 화면](../screenshots/00-hero-overview.png)

### 개요 — 정확도 지표와 위험도 규칙 vs 사람 판정

![개요 — 정확도 지표와 위험도 규칙 vs 사람 판정](../screenshots/01-overview.png)

### CR 목록 — 범위 판정·위험도·참고 소요

![CR 목록 — 범위 판정·위험도·참고 소요](../screenshots/02-cr-list.png)

### 세션 상세 — 첫 화면 (10단계 진행·판정 요약)

![세션 상세 — 첫 화면 (10단계 진행·판정 요약)](../screenshots/00-hero-session.png)

### 세션 상세 — 영향 범위

![세션 상세 — 영향 범위](../screenshots/03-session-impact.png)

### 세션 상세 — 계약 범위

![세션 상세 — 계약 범위](../screenshots/05-session-scope.png)

### 세션 상세 — 위험도·소요

![세션 상세 — 위험도·소요](../screenshots/04-session-risk-effort.png)

### 세션 상세 — 하네스 기록

![세션 상세 — 하네스 기록](../screenshots/07-session-harness.png)

### 세션 상세 — 분석서

![세션 상세 — 분석서](../screenshots/06-session-report.png)

### 하네스 기록 — 모든 접수·제출·거부·계산 (decisions.tsv)

![하네스 기록 — 모든 접수·제출·거부·계산 (decisions.tsv)](../screenshots/08-harness-log.png)

### 하네스 지침 — 10단계, 단계별 게이트·도구·지시문

![하네스 지침 — 10단계, 단계별 게이트·도구·지시문](../screenshots/09-harness-guide.png)

### CR 접수 — 그냥 적으면 요청서 초안 + Claude 붙여넣기 문구 + 자동 조립 지시문

![CR 접수 — 그냥 적으면 요청서 초안 + Claude 붙여넣기 문구 + 자동 조립 지시문](../screenshots/10b-intake-freetext.png)

### CR 접수·실행 — xlsx 요청서 양식 검증 후 실행 방식 선택

![CR 접수·실행 — xlsx 요청서 양식 검증 후 실행 방식 선택](../screenshots/10-intake.png)

### 개요 — 다크 테마

![개요 — 다크 테마](../screenshots/11-overview-dark.png)

### 모바일 — 개요

![모바일 — 개요](../screenshots/12-mobile-overview.png)

### 모바일 — CR 목록

![모바일 — CR 목록](../screenshots/13-mobile-cr-list.png)

## 다시 돌리기

```bash
pip install playwright && python -m playwright install chromium   # 처음 한 번
python ripple-web/ui-test/run_ui_test.py                          # 또는 scripts\ui-test.bat
```

테스트 데이터는 매번 임시 작업 폴더에 정답셋 15건을 재생해서 만든다 (`work/` 는 건드리지 않음).
