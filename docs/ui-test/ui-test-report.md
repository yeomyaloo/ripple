# 화면 테스트 결과

> 2026-10-31 22:44 · Playwright 1.63.0 · 헤드리스 Chromium · 30.8초
> 도구: [`webapp-testing` 스킬](../../skills/webapp-testing/SKILL.md) (`with_server.py` 로 서버 실행) + [`ripple-web/ui-test/`](../../ripple-web/ui-test/)

## 요약: **43 / 43 통과** ✅

| 영역 | 점검 | 결과 |
|---|---|---|
| 홈 | 1건 | 1/1 ✅ |
| 공통 | 4건 | 4/4 ✅ |
| 품질 지표 | 1건 | 1/1 ✅ |
| CR 목록 | 3건 | 3/3 ✅ |
| 분석 상세 | 13건 | 13/13 ✅ |
| 고객 보고서 | 3건 | 3/3 ✅ |
| 인프라·보안 | 4건 | 4/4 ✅ |
| 현장 문서 | 3건 | 3/3 ✅ |
| 처리 기록 | 1건 | 1/1 ✅ |
| 분석 규칙 | 1건 | 1/1 ✅ |
| CR 접수 | 3건 | 3/3 ✅ |
| 모바일 | 6건 | 6/6 ✅ |

## 상세

| ID | 영역 | 시나리오 | 결과 | 확인 내용 |
|---|---|---|---|---|
| UI-01 | 홈 | 업무 현황(KPI·할 일·최근 분석), 개발 용어 없음 | PASS | 업무 KPI 6개 · 할 일 9건 · 개발 용어 없음 |
| UI-01b | 공통 | 개발자 메뉴 묶음 | PASS | 개발자 묶음(처리 기록·분석 규칙·품질 지표) 접힘 → 펼침 |
| UI-01c | 품질 지표 | 정확도 지표를 쉬운 말로 | PASS | 품질 지표 — 쉬운 설명·읽는 법 |
| UI-02 | CR 목록 | CR 20건 목록 표시 (앱 15 + 인프라·보안 5) | PASS | CR 20건 (인프라·보안 배지 5) |
| UI-03 | CR 목록 | 번호 검색 | PASS | CR-005 검색 → 1건 |
| UI-04 | CR 목록 | 위험도 필터 | PASS | 위험도 상 5건만 표시 |
| UI-05 | 분석 상세 | 목록 행 클릭 → 분석 상세 이동 | PASS | /session/CR-001-20261031-224346-545 |
| UI-06a | 분석 상세 | 탭 '영향 범위' | PASS | 본문 6253자 |
| UI-06b | 분석 상세 | 탭 '무상·유상' | PASS | 본문 1173자 |
| UI-06c | 분석 상세 | 탭 '위험도·공수' | PASS | 본문 2882자 |
| UI-06d | 분석 상세 | 탭 '일정' | PASS | 본문 1623자 |
| UI-06e | 분석 상세 | 탭 '고칠 문서' | PASS | 본문 1197자 |
| UI-06f | 분석 상세 | 탭 '확인 필요' | PASS | 본문 1200자 |
| UI-06g | 분석 상세 | 탭 '검토·승인' | PASS | 본문 1158자 |
| UI-06h | 분석 상세 | 탭 '처리 기록' | PASS | 본문 1949자 |
| UI-06i | 분석 상세 | 탭 '분석서' | PASS | 본문 7764자 |
| UI-06m | 분석 상세 | 유사 과거 CR 실적 카드 | PASS | 유사 과거 CR 1건 · 실적 vs 참고 범위 표시 |
| UI-06j | 분석 상세 | 탭별 내려받기(엑셀) | PASS | '영향 범위' 탭 → CR-001_영향도분석_영향범위_초안.xlsx (요약 + 영향 범위 시트) |
| UI-06k | 분석 상세 | 검토·승인 (수정 사유 필수) | PASS | 사유 없이 위험도 수정 → 거부, 사유·공수·단가 입력 후 승인 → 확정 |
| UI-12 | 고객 보고서 | KPI·차트·확정 도장 | PASS | KPI 8개 · 상태 확정 · 예상 금액 4,950,000원 · 내부 용어 없음 |
| UI-13a | 고객 보고서 | PDF 내려받기 (KPI 화면 포함) | PASS | CR-001_영향도분석_확정.pdf 566KB |
| UI-13b | 고객 보고서 | 엑셀 내려받기 | PASS | CR-001_영향도분석_확정.xlsx 10KB |
| UI-14a | 인프라·보안 | 운영 환경 영향 (서버별 작업 방식·서비스 중단) | PASS | DB 업그레이드 — 서버 8대, 중단 10분(대기 서버 전환), 운영 반영 타일 |
| UI-14b | 인프라·보안 | 일정 탭 (단계 막대·운영 반영일) | PASS | 단계 막대 7개 · 위원회 승인 → 점검 2회 |
| UI-14c | 인프라·보안 | 변경 동결·서버 준비 기간 반영 | PASS | 증설 — 서버 자원 준비 + 변경 동결(12/21~1/4) 연기 표시 |
| UI-14d | 인프라·보안 | 보안 긴급 변경 표시 | PASS | 보안 CRITICAL — 긴급 변경(평일 야간), 보안 배지 |
| UI-14e | 현장 문서 | 취약점 공지와 운영 설치 버전 대조 | PASS | CVE → 등록 공지 → 운영 설치 10.1.20 영향 범위 안 (해당) |
| UI-14f | 현장 문서 | 연계·배치 영향과 과거 장애 이력 | PASS | 결제 연계 IF-001·002(상대 시험) + 결제 지연 장애 이력·재발 방지 |
| UI-14g | 현장 문서 | 계약 단가 불러오기 | PASS | 계약 단가표(CON-RATE-2025) 값 채움 — 저장 전까지 확정 아님 |
| UI-07 | 처리 기록 | 처리 기록 표·필터 | PASS | 기록 204행 중 하네스 계산 100행 필터 |
| UI-08 | 분석 규칙 | 단계별 규칙 전환 | PASS | 단계 버튼 → '영향 위치 찾기' 설명·자동 검사 항목 표시 |
| UI-09a | CR 접수 | 자유 문장 접수 → 초안·세션·복사 문구 | PASS | 자유 문장 → 요청서 초안 CR-9xx + 붙여넣기 문구 + 맥락 조립 지시문(MemberGrade) |
| UI-09 | CR 접수 | 정상 요청서 업로드 → 검증 통과 | PASS | CR-001.xlsx → 양식 검증 통과 |
| UI-10 | CR 접수 | 잘못된 요청서 → 오류 사유 표시 | PASS | 필수 칸 빠진 요청서 → 양식 오류 7건 표시 |
| UI-11 | 공통 | 다크 테마 전환 | PASS | 다크 테마 배경 rgb(13, 13, 13) |
| UI-15a | 모바일 | 홈 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-15b | 모바일 | CR 목록 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-15c | 모바일 | 처리 기록 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-15d | 모바일 | 분석 규칙 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-15e | 모바일 | CR 접수 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-15f | 모바일 | 고객 보고서 가로 넘침 없음 | PASS | scrollWidth=390, clientWidth=390 |
| UI-16 | 공통 | 브라우저 콘솔 오류 없음 | PASS | 0건 |
| UI-17 | 공통 | API 실패 응답 없음 | PASS | 0건 |

## 화면 캡처

### 홈 — 업무 현황

![홈 — 업무 현황](../screenshots/00-hero-overview.png)

### 홈 — 할 일·무상/유상·위험도·최근 분석

![홈 — 할 일·무상/유상·위험도·최근 분석](../screenshots/01-overview.png)

### 품질 지표 — 리플이 얼마나 정확한지 (개발자 메뉴)

![품질 지표 — 리플이 얼마나 정확한지 (개발자 메뉴)](../screenshots/01b-quality.png)

### CR 목록 — 범위 판정·위험도·참고 소요

![CR 목록 — 범위 판정·위험도·참고 소요](../screenshots/02-cr-list.png)

### 분석 상세 — 첫 화면 (진행 단계·판정 요약)

![분석 상세 — 첫 화면 (진행 단계·판정 요약)](../screenshots/00-hero-session.png)

### 분석 상세 — 영향 범위

![분석 상세 — 영향 범위](../screenshots/03-session-impact.png)

### 분석 상세 — 무상·유상

![분석 상세 — 무상·유상](../screenshots/05-session-scope.png)

### 분석 상세 — 위험도·공수

![분석 상세 — 위험도·공수](../screenshots/04-session-risk-effort.png)

### 분석 상세 — 검토·승인

![분석 상세 — 검토·승인](../screenshots/07b-session-review.png)

### 분석 상세 — 처리 기록

![분석 상세 — 처리 기록](../screenshots/07-session-harness.png)

### 분석 상세 — 분석서

![분석 상세 — 분석서](../screenshots/06-session-report.png)

### 분석 상세 — 담당자 검토·승인 (판정 수정·공수·단가·확인 답변)

![분석 상세 — 담당자 검토·승인 (판정 수정·공수·단가·확인 답변)](../screenshots/07b-session-review.png)

### 고객 보고서 — KPI·차트 + 본문 (PDF·엑셀 출력)

![고객 보고서 — KPI·차트 + 본문 (PDF·엑셀 출력)](../screenshots/12-client-report.png)

### 인프라 CR — 운영 환경 영향 (서버별 작업 방식·서비스 중단)

![인프라 CR — 운영 환경 영향 (서버별 작업 방식·서비스 중단)](../screenshots/15-infra-impact.png)

### 인프라 CR — 작업 일정 (점검 시간·위원회·희망일 대비)

![인프라 CR — 작업 일정 (점검 시간·위원회·희망일 대비)](../screenshots/16-infra-schedule.png)

### 현장 문서 연결 — 외부 연계·배치 영향, 같은 곳에서 난 과거 장애

![현장 문서 연결 — 외부 연계·배치 영향, 같은 곳에서 난 과거 장애](../screenshots/17-doc-context.png)

### 처리 기록 — 접수·AI 답변·반려·계산·승인·출력 (개발자 메뉴)

![처리 기록 — 접수·AI 답변·반려·계산·승인·출력 (개발자 메뉴)](../screenshots/08-harness-log.png)

### 분석 규칙 — 10단계, 단계마다 리플이 자동 검사하는 것 (개발자 메뉴)

![분석 규칙 — 10단계, 단계마다 리플이 자동 검사하는 것 (개발자 메뉴)](../screenshots/09-harness-guide.png)

### CR 접수 — 그냥 적으면 요청서 초안 + Claude 붙여넣기 문구 + 자동 조립 지시문

![CR 접수 — 그냥 적으면 요청서 초안 + Claude 붙여넣기 문구 + 자동 조립 지시문](../screenshots/10b-intake-freetext.png)

### CR 접수 — 엑셀 요청서 형식 확인 후 분석 방식 선택

![CR 접수 — 엑셀 요청서 형식 확인 후 분석 방식 선택](../screenshots/10-intake.png)

### 홈 — 다크 테마

![홈 — 다크 테마](../screenshots/11-overview-dark.png)

### 모바일 — 홈

![모바일 — 홈](../screenshots/12-mobile-overview.png)

### 모바일 — CR 목록

![모바일 — CR 목록](../screenshots/13-mobile-cr-list.png)

### 모바일 — 고객 보고서

![모바일 — 고객 보고서](../screenshots/14-mobile-report.png)

## 다시 돌리기

```bash
pip install playwright && python -m playwright install chromium   # 처음 한 번
python ripple-web/ui-test/run_ui_test.py                          # 또는 scripts\ui-test.bat
```

테스트 데이터는 매번 임시 작업 폴더에 정답셋 15건을 재생해서 만든다 (`work/` 는 건드리지 않음).
