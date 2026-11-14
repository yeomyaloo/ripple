# sample-docs/ — 파일 수집 시연·시험용 가상 문서

`ripple ingest` 와 대시보드 **지식 문서** 화면에 바로 올려 볼 수 있는 문서. 모두 가상 데이터.
다시 만들기: `python scripts/gen_ingest_samples.py` (reportlab·pypdf·python-docx·openpyxl·python-pptx·pillow, Chrome 필요)

| 파일 | 일부러 넣은 어려움 | 기대 결과 |
|---|---|---|
| contract-2col.pdf | 2단 편집, 쪽마다 머리말·꼬리말·쪽번호, 표, ToUnicode 없는 한글 CID 글꼴 | 잘 읽음 — 조항 순서 그대로, 머리말·꼬리말 뺌 |
| contract-print-locked.pdf | 인쇄·복사 제한 암호(AES-256, 열기 암호 없음) | 잘 읽음 (참고 1건) |
| contract-open-locked.pdf | 열기 암호 | 암호가 걸려 있음 — 거절 |
| contract-broken-xref.pdf | 상호참조표 위치가 틀림 | 잘 읽음 (객체를 직접 훑음) |
| contract-truncated.pdf | 파일 뒷부분이 잘림 | 확인 필요 — 읽힌 데까지 |
| scanned.pdf | 글자 없이 이미지만 | 스캔본 — 글자 인식(OCR) 필요 |
| minutes-chrome.pdf | 브라우저 인쇄 기본 머리말·꼬리말(날짜·제목·파일 경로·쪽번호) | 잘 읽음 — 머리말·꼬리말 뺌 |
| ops-guide-chrome.pdf | 브라우저 2단 인쇄 (Identity-H 글꼴) | 잘 읽음 |
| handbook-wordwrap.pdf | 5쪽 24장 긴 문서, 어절(띄어쓰기) 단위 줄바꿈 | 잘 읽음 — 줄 이음 자리 띄어쓰기 그대로, 장마다 색인 |
| requirements.docx | 제목 스타일·목록·표 | 잘 읽음 |
| requirements-docx-named.pdf | 워드 파일인데 확장자가 .pdf | 워드로 읽고 알려 줌 |
| cr-register.xlsx | 병합 제목, 날짜 서식, 값이 저장 안 된 수식, 숨김 시트 | 잘 읽음 (참고 2건) |
| release-procedure.pptx | 슬라이드 제목·목록·표·발표자 메모 | 잘 읽음 |
| security-check.hwpx | 한글 문단·표 | 잘 읽음 |
| timesheet-cp949.csv | 한글 윈도우 인코딩(MS949), 따옴표 안 쉼표 | 잘 읽음 (참고 1건) |
| ops-manual.hwp | 한글 기본 형식(HWP 5.0) — 압축된 본문·탭·번호 제목 | 잘 읽음 — 번호 줄은 제목, 아래 문단 위치는 제목으로 |
| broken.hwp | 머리만 있는 손상된 한글 파일 | 읽기 실패 — "한글 파일 구조를 읽지 못했습니다" + 다시 저장 안내 |
