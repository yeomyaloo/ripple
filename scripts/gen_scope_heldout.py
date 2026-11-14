"""신규/변경 경계 규칙 검증용 새 CR 8건 — 규칙을 만들 때 보지 않은 요청으로 과적합 여부를 본다.

결과: scenarios/scope-heldout/cases/CR-021~028.json (요청서) · scenarios/scope-heldout/gold.json (범위 판정 정답)
정답은 기존 정답셋 20건의 사람 판정 원칙(정책값·표시 항목·검색 조건·단계 수 변경은 CHANGE, 새 업무 흐름·새 조작·새 외부 연계는 NEW,
기준선 미충족은 IN_SCOPE)을 그대로 따라 정했다. 만든 사람이 규칙도 만들었으므로 한계로 함께 적는다.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "scenarios" / "scope-heldout"

CRS = [
    ("CR-021", "포인트로도 결제하고 싶어요", "고객센터팀", "모아 둔 포인트로 주문 금액을 결제할 수 있게 해 주세요. 일부만 포인트로 내고 나머지는 카드로 낼 수도 있어야 합니다.",
     "포인트 사용처 확대", "2027-01-31", "중",
     "NEW", "REQ-PNT-001 의 포인트는 적립·회수만 정의 — 포인트를 결제에 쓰는 동작(차감·부분 결제)은 기준선에 없는 새 기능"),
    ("CR-022", "쿠폰 목록에 사용 횟수도 보여 주세요", "마케팅팀", "쿠폰별로 지금까지 몇 번 쓰였는지 쿠폰 목록에서 바로 보고 싶습니다.",
     "쿠폰 효과 확인", "2026-12-31", "하",
     "CHANGE", "REQ-CPN-001 조회 항목(코드·할인율·최대 할인 금액·만료일·재사용 여부)에 표시 항목 하나 추가 — 화면설계 변경"),
    ("CR-023", "로그인 실패 제한을 10회로 늘려 주세요", "운영팀", "비밀번호를 5번 틀리면 잠기는데 고객 불만이 많습니다. 10번까지 허용해 주세요.",
     "고객 불편", "2026-12-15", "중",
     "CHANGE", "REQ-LGN-001 정책값(5회) 변경"),
    ("CR-024", "공지에 파일을 첨부하고 싶어요", "운영팀", "공지를 올릴 때 PDF 나 이미지 파일을 같이 올리고, 고객이 내려받을 수 있게 해 주세요.",
     "안내 자료 배포", "2027-01-15", "하",
     "NEW", "REQ-NTC-002 는 제목·작성자·내용 입력만 정의 — 파일 업로드·저장·내려받기는 기존 공지 기능이 하지 않던 새 동작"),
    ("CR-025", "주문 상세 결제금액이 이상해요", "고객센터팀", "쿠폰을 쓴 주문인데 주문 상세의 결제금액에 할인이 빠지지 않고 상품금액 그대로 나옵니다. 고객 문의가 들어왔어요.",
     "고객 문의", "2026-11-25", "상",
     "IN_SCOPE", "REQ-ORD-002 는 상품금액·할인·결제금액 표시를 정의 — 할인이 반영되지 않는 것은 기준선 미충족 결함"),
    ("CR-026", "매출 통계를 90일까지 보고 싶어요", "경영지원팀", "일별 매출 통계가 최근 30일만 나와서 분기 비교가 안 됩니다. 90일까지 볼 수 있게 해 주세요.",
     "분기 실적 비교", "2026-12-31", "하",
     "CHANGE", "REQ-STA-002 조회 기간 값(30일) 변경"),
    ("CR-027", "다른 택배사 배송 조회도 되게 해 주세요", "물류팀", "다음 달부터 택배사를 한 곳 더 씁니다. 새 택배사로 보낸 주문도 배송 조회가 되게 연동해 주세요.",
     "택배사 추가 계약", "2027-01-31", "중",
     "NEW", "기존 연계(IF-003)는 기존 택배사 한 곳 — 새 택배사 조회 연동은 새 외부 연계"),
    ("CR-028", "회원 탈퇴 기능을 만들어 주세요", "고객센터팀", "탈퇴를 원하는 고객이 있는데 지금은 방법이 없습니다. 관리자가 탈퇴 처리를 하면 개인정보를 지우고 로그인도 막아 주세요.",
     "개인정보 처리 요청 대응", "2027-01-31", "중",
     "NEW", "REQ-MBR-003 은 등록·수정만 정의 — 탈퇴 처리(개인정보 삭제·로그인 차단)는 기준선에 없는 새 업무 흐름"),
]


def main():
    (OUT / "cases").mkdir(parents=True, exist_ok=True)
    gold = {}
    for cid, title, dept, content, reason, desired, urg, decision, why in CRS:
        (OUT / "cases" / f"{cid}.json").write_text(json.dumps({
            "crId": cid, "title": title, "requestDate": "2026-11-14", "department": dept, "requester": "가상요청자",
            "content": content, "reason": reason, "desiredDate": desired, "urgency": urg, "attachments": ""},
            ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        gold[cid] = {"decision": decision, "rationale": why}
    (OUT / "gold.json").write_text(json.dumps(gold, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("written", OUT, len(gold), "건 —", {d: sum(1 for g in gold.values() if g["decision"] == d) for d in ("NEW", "CHANGE", "IN_SCOPE")})


if __name__ == "__main__":
    main()
