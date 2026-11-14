"""가상 2차 고도화 기능 목록(xlsx) 생성 — 정액 계약에서 '빼서 맞출 기능'을 고르는 근거.

모두 가상 데이터. 2차 고도화 사업은 총액이 정해진 정액 계약(knowledge/contracts/CON-PHASE2-2026.md)이라,
변경·추가 요청이 오면 돈을 더 받지 않고 아직 만들지 않은 기능을 빼거나 미뤄서 공수를 맞춘다.
"""
from pathlib import Path

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill

OUT = Path(__file__).resolve().parent.parent / "sample-artifacts" / "phase2-backlog.xlsx"

HEADER = ["기능ID", "분류", "기능명", "우선순위", "진행 상태", "예상 MD", "관련 요구사항", "비고", "선행 기능"]
# 선행 기능: 이 기능이 동작하려면 먼저 있어야 하는 기능 — 선행 기능을 빼면 이 기능도 함께 빠지고, 뺄 수 없는 기능의 선행 기능은 빼지 않는다
# 우선순위: 필수 > 높음 > 보통 > 낮음 / 진행 상태: 완료 · 개발 중 · 미착수
ROWS = [
    ("P2-001", "상품", "상품 리뷰·별점", "보통", "미착수", 6.0, "REQ-PRD-001", "구매 회원만 작성"),
    ("P2-002", "상품", "재입고 알림 신청", "낮음", "미착수", 4.0, "REQ-PRD-002", "알림은 이메일"),
    ("P2-003", "통계", "관리자 첫 화면 위젯 맞춤", "낮음", "미착수", 3.5, "REQ-STA-002", ""),
    ("P2-004", "주문", "주문 엑셀 일괄 등록", "보통", "미착수", 5.0, "REQ-ORD-003", "B2B 고객 요청"),
    ("P2-005", "회원", "회원 탈퇴 사유 통계", "낮음", "미착수", 2.5, "REQ-MBR-001", ""),
    ("P2-006", "공통", "모바일 앱 푸시 연동", "높음", "미착수", 8.0, "", "외부 푸시 서비스 연계"),
    ("P2-007", "쿠폰", "쿠폰 자동 발급 규칙", "높음", "개발 중", 6.0, "REQ-CPN-001", "진행률 40%"),
    ("P2-008", "인증", "간편 로그인(소셜)", "필수", "미착수", 7.0, "REQ-LGN-001", "계약 핵심 과업"),
    ("P2-009", "배송", "배송 추적 화면", "필수", "완료", 4.0, "REQ-DLV-001", ""),
    ("P2-010", "공지", "공지 첨부파일", "낮음", "미착수", 2.0, "REQ-NTC-002", ""),
    ("P2-011", "상품", "상품 비교하기", "낮음", "미착수", 3.0, "REQ-PRD-001", "비교 표에 별점 표시", "P2-001"),
    ("P2-012", "포인트", "포인트 소멸 예정 안내", "보통", "미착수", 3.0, "REQ-PNT-001", "소멸 30일 전 앱 푸시로 안내", "P2-006"),
]


def main():
    wb = Workbook()
    ws = wb.active
    ws.title = "2차 고도화 기능"
    ws.append(HEADER)
    for c in ws[1]:
        c.font = Font(bold=True)
        c.fill = PatternFill("solid", fgColor="DDE7F3")
    for r in ROWS:
        ws.append(list(r))
    for i, w in enumerate([10, 8, 24, 9, 10, 9, 14, 24, 10], start=1):
        ws.column_dimensions[chr(64 + i)].width = w
    for row in ws.iter_rows(min_row=2):
        for c in row:
            c.alignment = Alignment(wrap_text=True, vertical="top")
    wb.properties.creator = "ripple"
    wb.save(OUT)
    print("written", OUT, len(ROWS), "rows")


if __name__ == "__main__":
    main()
