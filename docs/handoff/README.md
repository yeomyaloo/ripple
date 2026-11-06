# 리플 세션 인계 (2026-11-06)

새 Claude Code 세션은 이 폴더부터 읽는다. claude.ai 'AI콘테스트' 프로젝트 문서(ripple-01~11) 중 필요한 것을 여기로 옮겨 두었다.

- `README.md` (이 파일): 인계 요약
- `ripple-10-문서수집.md`: 가장 최근 작업 (다른 PC에서 함)
- `ripple-09-실제AI-실측.md`: 실제 AI 실측 결과

## 먼저 확인할 것
- 이 PC의 저장소: `C:\Users\Yeomyaloo\Documents\GitHub\ripple`
- 10번 작업(문서 수집 — PDF·워드·엑셀·파워포인트·한글 파싱, `ripple ingest`)은 다른 PC(`C:\Users\jy088\Git\ripple`)에서 했다.
  - 그 작업이 원격에 push 됐는지 `git fetch` 후 `git log origin/main`으로 확인한다.
  - 여기 저장소에 `ripple-core/src/main/java/com/ripple/ingest/` 가 없으면 아직 이 PC에 반영되지 않은 것이다. 사용자에게 알리고 어떻게 할지 묻는다.
- 커밋·push는 사용자가 직접 한다: `scripts\commit-and-push.bat`, 메시지는 `scripts/commit-message.txt`.

## 지금까지 된 것
- 하네스 10단계, 게이트 9종, MCP 도구 16종. 앱 CR 15건과 인프라·보안 CR 5건(정답셋 포함)
- 인프라·보안 영향도: 서버·구성요소·방화벽, 서비스 중단, 일정 (docs/infra.md)
- 현장 문서 연결: 인터페이스·배치·장애·보안 공지·절차·단가·타임시트 (docs/documents.md)
- 실제 AI 30회 실측 (docs/experiment.md, scripts/experiment/, CLI `ripple tool`)
  - 리플이 앞선 것: 정밀도 0.57 → 0.85, 근거 오류 5 → 0, 반복 일치도 0.74 → 0.89
  - 약점: 범위 판정이 신규(NEW)를 변경(CHANGE)으로 기움, 시간 2배
- README: 실측 비교 표, 구조도(mermaid)
- 화면 다듬기
  - 홈은 요청함: 급한 순 정렬, 한 줄에 결론
  - 분석 상세: 맨 위 결론 한 줄, 탭 5개(요약·고칠 곳·비용·일정·검토·승인·기록)
  - 개발자 정보는 '기록' 탭으로 옮김
  - 화면 테스트 40/40
- (다른 PC) 문서 수집: 단위 테스트 49, 화면 테스트 46/46

## 남은 후보
- PDF 파싱 보강
  - 사용자가 요청했지만 아직 시작하지 않음
  - 10번 문서의 한계: 한글 줄바꿈 붙임, 긴 문서 절 단위 분할, 스캔본 OCR, 옛 HWP
- 범위 판정(NEW vs CHANGE) 경계 규칙. 별도 CR 세트로 검증한 뒤 반영한다.
- 약한 모델(Haiku)로 실측 재실행
- CR 목록·새 변경 요청·고객 보고서 화면을 새 톤에 맞추기
- 발표 줄기
  - 문제 → 해결 → 증거(실측·돌려보낸 사례) → 확장(인프라)
  - 데이터는 회사 지침상 가상

## 사용자 선호
- 한국어로, 짧게 끊어 쓴다
- 한국어로 쓸 수 있는 말은 영어로 쓰지 않는다
- 화면 문구에 개발 용어를 쓰지 않는다
