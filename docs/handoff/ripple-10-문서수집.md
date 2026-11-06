# ripple 10 — 지식 문서 수집 (PDF·워드·엑셀·파워포인트·한글·CSV)

2026-11-03 · PC 폴더 C:\Users\jy088\Git\ripple 에 반영 (커밋 전, 메시지는 scripts/commit-message.txt)

## 만든 것
- com.ripple.ingest (외부 라이브러리 없음)
  - DocParser: 형식 판별, 시그니처 우선
  - PdfParser·Pdf·PdfFont·PdfCrypt: PDF 직접 해석
  - OfficeParser: docx·xlsx·pptx·hwpx
  - TextCleaner, TableText, SafeZip, TextDecode, Ingestor
- PDF
  - 객체 직접 훑기 (xref 깨짐·잘린 파일 대응)
  - ObjStm, Flate·LZW·AHx·A85
  - 글자 변환: ToUnicode → UHC/UCS2 → 글리프 이름 → 내장 TrueType cmap
  - 배치: 위치로 줄·2단(세로 빈 띠, 표와 구분)·표 칸 복원
  - 머리말·꼬리말 제거: 본문과 떨어진 띠 + 같은 자리 반복, 태그 PDF 꾸밈 요소, 쪽번호 패턴
  - 줄 잇기 (한글-한글은 붙임)
  - 인쇄 제한 암호 해제 (RC4·AES-128·AES-256). 열기 암호와 스캔본은 거절
- 저장: knowledge/ingested/DOC-<sha8>.md, 초안(draft)으로 들어가고 승인해야 검색됨
  - 줄마다 `<!-- 위치: p.3 -->` → 검색 결과 출처 "파일 3쪽 / 시트 'X' 12행 / 슬라이드 2"
  - 원본은 work/knowledge-originals
- 스키마: type doc + ingest 설정. tools.yaml 검색 설명 갱신. specHash 02a200a82ea6a80b
- CLI: `ripple ingest <파일|폴더> [--type] [--approve] [--title]`, `ripple knowledge approve|draft DOC-…`
- 대시보드 '지식 문서' 화면 + /api/knowledge* 7종
- sample-docs/ 15개 + scripts/gen_ingest_samples.py, verify 1-2b 절 15/15

## 결과
- 단위 테스트 49 통과 (IngestTest 8 추가), verify 통과, 화면 테스트 46/46, 스크린샷 18~20 추가

## 알려진 한계·다음 후보
- 한글 줄바꿈이 띄어쓰기 자리였어도 붙여서 이음 (검색에는 유리, 읽을 때 가끔 붙어 보임)
- 긴 문서도 한 문서로 색인 (BM25 길이 보정으로 점수 낮아짐) → 절 단위 나누기 후보
- 스캔본 OCR 미연결, 옛 HWP 형식 직접 읽기 없음
