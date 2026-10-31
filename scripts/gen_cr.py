"""가상 CR 20건(앱 15 + 인프라·보안 5, json + xlsx), CR 입력 양식, 정답셋(gold), 평가용 INTENT 키워드 생성.

정답셋의 근거(evidence)는 패턴으로 찾아 '파일:줄' 로 기록한다 — 샘플 소스를 고치면 다시 실행.
모든 CR·요청자·부서는 가상이다.
"""
import json
from pathlib import Path

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.worksheet.datavalidation import DataValidation

ROOT = Path(__file__).resolve().parent.parent
SP = ROOT / "sample-project"
CR = ROOT / "cr"
for d in ("cases", "gold", "eval", "template"):
    (CR / d).mkdir(parents=True, exist_ok=True)

J = "src/main/java/com/example/shop/"
M = "src/main/resources/mapper/"
T = "src/main/resources/templates/"
DDL = "src/main/resources/db/schema.sql"
DATA = "src/main/resources/db/data.sql"


def ev(path, pattern, nth=1):
    lines = (SP / path).read_text(encoding="utf-8").splitlines()
    hit = 0
    for i, line in enumerate(lines, start=1):
        if pattern in line:
            hit += 1
            if hit == nth:
                return f"{path}:{i}"
    raise SystemExit(f"pattern not found: {path} :: {pattern}")


def src(name, change, pattern):
    path = J + name
    return {"kind": "SOURCE", "target": path, "change": change, "evidence": ev(path, pattern)}


def sql(mapper, sid, change):
    path = M + mapper + ".xml"
    return {"kind": "SQL", "target": f"{mapper}.{sid}", "change": change, "evidence": ev(path, f'id="{sid}"')}


def scr(sid, tpl, change, pattern):
    return {"kind": "SCREEN", "target": sid, "change": change, "evidence": ev(T + tpl, pattern)}


def tpl(path, change, pattern):
    return {"kind": "SOURCE", "target": T + path, "change": change, "evidence": ev(T + path, pattern)}


def tbl(name, change, pattern=None):
    return {"kind": "TABLE", "target": name, "change": change, "evidence": ev(DDL, pattern or f"CREATE TABLE {name} ")}


def code(group, change):
    return {"kind": "CODE", "target": group, "change": change, "evidence": ev(DATA, f"'{group}'")}


def new(kind, target, change):
    return {"kind": kind, "target": target, "change": change, "evidence": None, "newItem": True}


def file_src(path, change, pattern):
    return {"kind": "SOURCE", "target": path, "change": change, "evidence": ev(path, pattern)}


REQ_TEXT = {}
from openpyxl import load_workbook  # noqa: E402

for row in load_workbook(ROOT / "sample-artifacts/requirements-baseline.xlsx").active.iter_rows(min_row=2, values_only=True):
    REQ_TEXT[row[0]] = row[3]


def quote(rid, part):
    assert part in REQ_TEXT[rid], (rid, part)
    return {"requirementId": rid, "text": part}


CASES = []


def case(cr, intent, impacts, excluded, scope, improve, expected):
    CASES.append((cr, intent, impacts, excluded, scope, improve, expected))


def intent(types, keywords, value_set=None, new_values=None, policy=None, new_policy_value=None, external=None, questions=None):
    return {"changeTypes": types, "keywords": keywords, "valueSet": value_set, "newValues": new_values or [],
            "policyConstant": policy, "newPolicyValue": new_policy_value, "externalSystems": external or [],
            "questions": questions or []}


def cr(no, title, dept, content, reason, urgency, desired):
    return {"crId": f"CR-{no:03d}", "title": title, "requestDate": f"2026-10-{(no % 20) + 1:02d}", "department": dept,
            "requester": f"가상요청자{no:02d}", "content": content, "reason": reason, "desiredDate": desired,
            "urgency": urgency, "attachments": ""}


# ------------------------------------------------------------------ CR-001 VIP 등급 신설
case(cr(1, "VIP 등급 만들어 주세요", "마케팅팀",
        "골드 위에 VIP 등급을 하나 더 만들어 주세요. 누적 구매 300만원 넘는 분들은 VIP로 올려 주시고, 할인은 7%, 적립은 5%로 해 주세요. "
        "회원 목록, 상세, 통계 화면에서도 VIP가 보여야 합니다.",
        "우수 고객 이탈 방지 프로모션", "상", "2026-11-30"),
     intent(["CODE_VALUE_ADD", "POLICY_VALUE_CHANGE"], ["등급", "VIP", "grade", "할인", "적립"], "MemberGrade", ["VIP"],
            questions=["VIP 승급 기준(누적 300만원)의 산정 기간이 기존과 같은 '누적'인지 확인 필요", "기존 GOLD 회원 중 대상자 일괄 승급 여부"]),
     [src("member/MemberGrade.java", "VIP 상수 추가", "GOLD(\"골드\")"),
      src("member/GradeService.java", "VIP 기준 상수·산정·다음 등급 switch 추가", "switch (member.getGrade())"),
      src("discount/DiscountPolicy.java", "VIP 할인율 7% case 추가", "switch (grade)"),
      src("point/PointService.java", "VIP 적립률 5% case 추가", "switch (grade)"),
      sql("StatMapper", "selectGradeStats", "CASE 에 VIP 추가"),
      scr("SCR-MBR-001", "member/list.html", "등급 콤보에 VIP 추가", 'value="GOLD"'),
      scr("SCR-MBR-002", "member/detail.html", "VIP 배지 추가", "th:case=\"'GOLD'\""),
      scr("SCR-MBR-003", "member/form.html", "등급 선택에 VIP 추가", 'value="GOLD"'),
      scr("SCR-ORD-003", "order/form.html", "혜택 안내 문구에 VIP 추가", "등급 할인"),
      tbl("TB_MEMBER", "CK_MEMBER_GRADE 에 VIP 추가", "CK_MEMBER_GRADE"),
      code("MEMBER_GRADE", "공통코드 VIP 추가"),
      ],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-MBR-004", "REQ-MBR-005", "REQ-MBR-006"],
      "quotes": [quote("REQ-MBR-004", "회원 등급은 브론즈, 실버, 골드 3단계로 운영한다."),
                 quote("REQ-MBR-006", "등급별 할인율은 실버 3%, 골드 5%")],
      "rationale": "기준선은 3단계 등급과 등급별 혜택을 명시 — 4단계로 늘리는 것은 기준선 변경"},
     {"suggestions": [{"title": "등급을 공통코드 기반으로 일원화", "detail": "enum·switch·SQL CASE·화면에 흩어진 등급 값을 공통코드+정책 테이블로 모으면 다음 등급 추가 시 수정 범위가 줄어듭니다."}]},
     {"scope": "CHANGE", "risk": "HIGH",
      "artifacts": {"requirements": ["REQ-MBR-004", "REQ-MBR-005", "REQ-MBR-006"],
                    "screens": ["SCR-MBR-001", "SCR-MBR-002", "SCR-MBR-003", "SCR-ORD-003", "SCR-STA-001"],
                    "tcs": ["TC-MBR-002", "TC-MBR-003", "TC-MBR-004", "TC-MBR-007", "TC-MBR-008", "TC-PNT-001", "TC-STA-001"]}})

# ------------------------------------------------------------------ CR-002 회원 목록 연락처 표시
case(cr(2, "회원 목록에 전화번호도 보여 주세요", "고객센터",
        "회원 목록 화면에서 전화번호가 안 보여서 매번 상세로 들어가야 합니다. 목록 표에 연락처 칸을 추가해 주세요.",
        "상담 응대 시간 단축", "하", "2026-11-15"),
     intent(["SCREEN_CHANGE"], ["회원 목록", "연락처", "phone", "member"]),
     [scr("SCR-MBR-001", "member/list.html", "목록 표에 연락처 컬럼 추가", "<th>이메일</th>")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-MBR-001"],
      "quotes": [quote("REQ-MBR-001", "관리자는 회원 목록을 이름·아이디, 등급, 상태 조건으로 검색하고 20건 단위로 조회할 수 있어야 한다.")],
      "rationale": "목록 표시 항목 추가는 화면설계 변경"},
     {"suggestions": [{"title": "연락처 마스킹", "detail": "목록에서는 010-****-1234 형태로 마스킹 표시를 권장합니다."}]},
     {"scope": "CHANGE", "risk": "LOW",
      "artifacts": {"requirements": ["REQ-MBR-001"], "screens": ["SCR-MBR-001"], "tcs": ["TC-MBR-001"]}})

# ------------------------------------------------------------------ CR-003 취소 기간 7→14일
case(cr(3, "주문 취소 기간을 2주로 늘려 주세요", "CS팀",
        "지금은 주문하고 7일 안에만 취소가 되는데, 고객 문의가 많아서 14일까지 취소되게 바꿔 주세요.",
        "취소 관련 민원 감소", "중", "2026-11-10"),
     intent(["POLICY_VALUE_CHANGE"], ["취소", "cancel", "기간"], policy="CANCEL_LIMIT_DAYS", new_policy_value="14"),
     [src("order/OrderPolicy.java", "CANCEL_LIMIT_DAYS 7→14", "CANCEL_LIMIT_DAYS = 7"),
      src("order/CancelService.java", "오류 메시지 '7일' 문구 수정", "7일 이내"),
      scr("SCR-ORD-004", "order/cancel.html", "안내 문구 7일→14일", "7일 이내")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-ORD-004"],
      "quotes": [quote("REQ-ORD-004", "주문 후 7일 이내이며 배송이 시작되지 않은 주문은 취소할 수 있다.")],
      "rationale": "기준선 정책값(7일) 변경"},
     {"suggestions": [{"title": "정책값 설정화", "detail": "취소 가능 기간을 설정 테이블로 옮기고 화면 문구는 그 값을 참조하게 하면 문구 불일치가 사라집니다."}]},
     {"scope": "CHANGE", "risk": "LOW",
      "artifacts": {"requirements": ["REQ-ORD-004"], "screens": ["SCR-ORD-004"], "tcs": ["TC-ORD-005", "TC-ORD-006"]}})

# ------------------------------------------------------------------ CR-004 정기배송(구독) 신설
case(cr(4, "정기배송 주문 기능 추가", "영업기획팀",
        "생활용품을 매달 자동으로 주문해 주는 정기배송을 만들고 싶습니다. 주기(2주/4주)를 고르고, 매 회차마다 자동 결제·주문이 생성되며, "
        "고객이 언제든 해지할 수 있어야 합니다. 관리 화면에서 구독 목록도 봐야 합니다.",
        "재구매율 향상 신규 사업", "중", "2026-12-31"),
     intent(["NEW_FEATURE", "FIELD_ADD"], ["정기배송", "구독", "subscription", "주문", "order", "결제"],
            questions=["회차별 자동 결제 실패 시 처리(재시도·해지) 정책", "정기배송 할인 적용 여부"]),
     [src("order/OrderService.java", "회차 주문 생성 진입점 분리(placeOrder 재사용)", "public Long placeOrder"),
      src("payment/PaymentService.java", "자동결제(빌링) 호출 추가", "public String pay"),
      sql("OrderMapper", "insertOrder", "구독 회차 ID 컬럼 추가"),
      tbl("TB_ORDER", "SUBSCRIPTION_ID 컬럼 추가"),
      scr("SCR-ORD-003", "order/form.html", "정기배송 선택 옵션 추가", "<legend>결제수단</legend>"),
      new("TABLE", "TB_SUBSCRIPTION", "구독 테이블 신설"),
      new("SOURCE", J + "subscription/SubscriptionService.java", "구독 서비스·회차 생성 배치 신규"),
      new("SOURCE", J + "subscription/SubscriptionController.java", "구독 관리 컨트롤러 신규"),
      new("SCREEN", "SCR-SUB-001", "구독 목록 화면 신규")],
     [],
     {"decision": "NEW", "requirementIds": [], "quotes": [],
      "rationale": "기준선에 정기배송·구독 관련 요구사항 없음 — 신규 기능"},
     {"suggestions": [{"title": "결제 대행사 빌링키 확인", "detail": "자동결제는 대행사 빌링 계약이 필요합니다. 외부 협의를 먼저 진행하세요."}]},
     {"scope": "NEW", "risk": "HIGH",
      "artifacts": {"requirements": ["REQ-ORD-003", "REQ-ORD-006"], "screens": ["SCR-ORD-003"], "tcs": ["TC-ORD-003", "TC-ORD-009", "TC-ORD-010"]}})

# ------------------------------------------------------------------ CR-005 카카오페이
case(cr(5, "카카오페이 결제 추가 요청", "영업기획팀",
        "결제할 때 카카오페이도 쓸 수 있게 해 주세요. 결제 대행사와 계약은 진행 중입니다. 취소·환불도 똑같이 되어야 합니다.",
        "간편결제 수요 대응", "상", "2026-12-15"),
     intent(["CODE_VALUE_ADD", "EXTERNAL_INTEGRATION"], ["결제수단", "카카오페이", "payment", "KAKAO_PAY"], "PaymentMethod", ["KAKAO_PAY"],
            external=["카카오페이 결제 대행"], questions=["대행사 API 규격·테스트 계정 일정", "부분취소 지원 여부"]),
     [src("payment/PaymentMethod.java", "KAKAO_PAY 상수 추가", "BANK_TRANSFER(\"계좌이체\")"),
      src("payment/PaymentService.java", "결제수단 switch 에 KAKAO_PAY 분기", "switch (order.getPaymentMethod())"),
      src("payment/CardPaymentGateway.java", "supports 조건 재검토(카카오페이 제외)", "method == PaymentMethod.CARD"),
      scr("SCR-ORD-003", "order/form.html", "결제수단 라디오에 카카오페이 추가", 'value="BANK_TRANSFER"'),
      tbl("TB_ORDER", "CK_PAYMENT_METHOD 에 KAKAO_PAY 추가", "CK_PAYMENT_METHOD"),
      code("PAYMENT_METHOD", "공통코드 KAKAO_PAY 추가"),
      new("SOURCE", J + "payment/KakaoPayGateway.java", "카카오페이 연동 게이트웨이 신규")],
     [],
     {"decision": "NEW", "requirementIds": [], "quotes": [],
      "rationale": "REQ-ORD-006 은 신용카드·계좌이체만 정의 — 신규 결제수단 연동은 신규 개발"},
     {"suggestions": [{"title": "결제수단 enum 과 공통코드 일원화", "detail": "결제수단 추가 시 enum·CHECK·공통코드·화면 4곳을 함께 바꿔야 합니다. 공통코드 기준으로 모으세요."}]},
     {"scope": "NEW", "risk": "MEDIUM",
      "artifacts": {"requirements": ["REQ-ORD-006"], "screens": ["SCR-ORD-003"], "tcs": ["TC-ORD-009", "TC-ORD-010"]}})

# ------------------------------------------------------------------ CR-006 재고 부족 주문 결함
case(cr(6, "재고가 없는데 주문이 들어가요", "운영팀",
        "재고가 0개인 상품도 주문이 완료되고 재고가 마이너스로 내려갑니다. 확인 부탁드립니다.",
        "재고 불일치로 출고 불가 건 발생", "상", "2026-10-31"),
     intent(["DEFECT_FIX"], ["재고", "stock", "주문", "checkStock"]),
     [src("product/StockService.java", "재고 수량 비교 로직 추가", "public void checkStock")],
     [],
     {"decision": "IN_SCOPE", "requirementIds": ["REQ-ORD-003"],
      "quotes": [quote("REQ-ORD-003", "재고가 부족한 상품은 주문할 수 없어야 한다.")],
      "rationale": "기준선 요구사항 미충족 결함 — 하자보수 범위"},
     {"suggestions": [{"title": "재고 차감 동시성", "detail": "조건부 UPDATE(STOCK >= 수량)로 차감해 동시 주문 시 음수 재고를 막으세요."}]},
     {"scope": "IN_SCOPE", "risk": "LOW",
      "artifacts": {"requirements": [], "screens": [], "tcs": ["TC-ORD-004"]}})

# ------------------------------------------------------------------ CR-007 공지 상단 고정
case(cr(7, "중요 공지를 맨 위에 고정하고 싶어요", "운영팀",
        "공지 등록할 때 '상단 고정'을 체크하면 목록 맨 위에 계속 보이게 해 주세요.",
        "중요 안내 노출", "하", "2026-11-30"),
     intent(["NEW_FEATURE", "FIELD_ADD"], ["공지", "notice", "상단 고정", "pinned"]),
     [src("notice/Notice.java", "pinned 필드 추가", "private int viewCount"),
      sql("NoticeMapper", "selectNotices", "고정 우선 정렬"),
      sql("NoticeMapper", "insertNotice", "PINNED 컬럼 저장"),
      tbl("TB_NOTICE", "PINNED 컬럼 추가"),
      scr("SCR-NTC-001", "notice/list.html", "고정 표시·정렬", "<th>제목</th>"),
      scr("SCR-NTC-002", "notice/form.html", "상단 고정 체크박스 추가", "th:field=\"*{writer}\"")],
     [],
     {"decision": "NEW", "requirementIds": [], "quotes": [],
      "rationale": "REQ-NTC-001 은 최신순 정렬만 정의 — 고정 기능은 기준선에 없음"},
     {"suggestions": [{"title": "고정 개수 제한", "detail": "고정 공지는 최대 3건 등으로 제한해 목록이 밀리지 않게 하세요."}]},
     {"scope": "NEW", "risk": "LOW",
      "artifacts": {"requirements": ["REQ-NTC-001", "REQ-NTC-002"], "screens": ["SCR-NTC-001", "SCR-NTC-002"], "tcs": ["TC-NTC-001", "TC-NTC-002"]}})

# ------------------------------------------------------------------ CR-008 쿠폰 재사용 결함
case(cr(8, "1회용 쿠폰이 계속 써져요", "마케팅팀",
        "WELCOME10 쿠폰은 한 번만 써야 하는데 같은 회원이 여러 번 쓰고 있습니다. 막아 주세요.",
        "프로모션 비용 초과", "상", "2026-10-28"),
     intent(["DEFECT_FIX"], ["쿠폰", "coupon", "재사용", "countUse"]),
     [src("coupon/CouponService.java", "사용 이력 확인 후 1회용 재사용 차단", "public long apply"),
      sql("CouponMapper", "countUse", "사용 이력 조회 활용(변경 없음, 호출 추가)")],
     [],
     {"decision": "IN_SCOPE", "requirementIds": ["REQ-CPN-002"],
      "quotes": [quote("REQ-CPN-002", "1회용 쿠폰은 회원당 1회만 사용할 수 있으며")],
      "rationale": "기준선 요구사항 미충족 결함"},
     {"suggestions": [{"title": "이미 사용된 건 점검", "detail": "재사용된 주문 건을 조회해 정산 영향(할인 금액)을 따로 보고하세요."}]},
     {"scope": "IN_SCOPE", "risk": "MEDIUM",
      "artifacts": {"requirements": [], "screens": [], "tcs": ["TC-CPN-003"]}})

# ------------------------------------------------------------------ CR-009 회원 목록 엑셀 다운로드
case(cr(9, "회원 목록 엑셀로 받고 싶어요", "마케팅팀",
        "검색한 회원 목록을 엑셀 파일로 내려받을 수 있게 버튼 하나 달아 주세요.",
        "캠페인 대상자 추출", "중", "2026-11-20"),
     intent(["NEW_FEATURE"], ["회원 목록", "엑셀", "다운로드", "member", "excel"]),
     [src("member/MemberController.java", "엑셀 다운로드 엔드포인트 추가", "public String list"),
      src("member/MemberService.java", "페이지 없이 전체 조회 메서드 추가", "public List<Member> search"),
      scr("SCR-MBR-001", "member/list.html", "엑셀 다운로드 버튼 추가", "<button type=\"submit\">검색</button>"),
      file_src("pom.xml", "엑셀 라이브러리(poi) 의존성 추가", "<dependencies>"),
      new("SOURCE", J + "member/MemberExcelWriter.java", "엑셀 생성 클래스 신규")],
     [],
     {"decision": "NEW", "requirementIds": [], "quotes": [],
      "rationale": "기준선에 다운로드 요구사항 없음"},
     {"suggestions": [{"title": "개인정보 다운로드 이력", "detail": "개인정보가 포함되므로 다운로드 사유·이력 기록을 함께 검토하세요."}]},
     {"scope": "NEW", "risk": "LOW",
      "artifacts": {"requirements": ["REQ-MBR-001"], "screens": ["SCR-MBR-001"], "tcs": ["TC-MBR-001"]}})

# ------------------------------------------------------------------ CR-010 로그인 이력 보관 180일
case(cr(10, "로그인 기록을 6개월 보관", "정보보호팀",
        "보안 점검 기준이 바뀌어서 로그인 이력을 90일이 아니라 180일 보관해야 합니다.",
        "내부 보안 지침 개정", "중", "2026-11-30"),
     intent(["POLICY_VALUE_CHANGE"], ["로그인 이력", "보관", "login"], policy="LOGIN_HIST_RETENTION_DAYS", new_policy_value="180"),
     [src("auth/LoginService.java", "LOGIN_HIST_RETENTION_DAYS 90→180", "LOGIN_HIST_RETENTION_DAYS = 90")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-LGN-002"],
      "quotes": [quote("REQ-LGN-002", "로그인 이력은 90일간 보관 후 삭제한다.")],
      "rationale": "기준선 정책값(90일) 변경"},
     {"suggestions": [{"title": "보관 용량 점검", "detail": "보관 기간이 2배가 되므로 TB_LOGIN_HIST 인덱스·용량을 확인하세요."}]},
     {"scope": "CHANGE", "risk": "LOW",
      "artifacts": {"requirements": ["REQ-LGN-002"], "screens": [], "tcs": ["TC-LGN-002"]}})

# ------------------------------------------------------------------ CR-011 회원 검색 연락처 조건
case(cr(11, "전화번호로 회원 찾기", "고객센터",
        "고객이 전화로 문의하면 번호로 찾아야 하는데 지금은 이름이랑 아이디로만 검색됩니다. 연락처로도 검색되게 해 주세요.",
        "상담 응대", "중", "2026-11-15"),
     intent(["QUERY_CHANGE", "SCREEN_CHANGE"], ["회원 검색", "연락처", "phone", "searchCondition", "member"]),
     [sql("MemberMapper", "searchCondition", "PHONE 조건 추가"),
      src("member/MemberSearchDto.java", "phone 검색 필드 추가", "private String keyword"),
      scr("SCR-MBR-001", "member/list.html", "검색조건에 연락처 입력 추가", "placeholder=")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-MBR-001"],
      "quotes": [quote("REQ-MBR-001", "이름·아이디, 등급, 상태 조건으로 검색")],
      "rationale": "기준선 검색 조건 변경"},
     {"suggestions": [{"title": "부분 일치 검색 성능", "detail": "LIKE 검색 시 인덱스를 못 타므로 뒷자리 4자리 컬럼 분리를 검토하세요."}]},
     {"scope": "CHANGE", "risk": "LOW",
      "artifacts": {"requirements": ["REQ-MBR-001"], "screens": ["SCR-MBR-001"], "tcs": ["TC-MBR-001", "TC-MBR-002"]}})

# ------------------------------------------------------------------ CR-012 배송 목록 회원명 표시
case(cr(12, "배송 목록에 주문자 이름 표시", "물류팀",
        "배송 목록에 주문번호만 있어서 누구 주문인지 모르겠어요. 주문자 이름이랑 주문일도 같이 보여 주세요.",
        "출고 확인 편의", "하", "2026-11-30"),
     intent(["QUERY_CHANGE", "SCREEN_CHANGE"], ["배송 목록", "delivery", "주문자", "주문일"]),
     [sql("DeliveryMapper", "selectDeliveries", "TB_ORDER·TB_MEMBER 조인 추가"),
      src("delivery/Delivery.java", "memberName·orderedAt 필드 추가", "private String trackingNo"),
      scr("SCR-DLV-001", "delivery/list.html", "컬럼 2개 추가", "<th>수령인</th>"),
      src("delivery/DeliveryService.java", "변경 없음 — 조회 결과 전달만", "public List<Delivery> list")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-DLV-001"],
      "quotes": [quote("REQ-DLV-001", "관리자는 배송 상태별로 배송 목록을 조회할 수 있다.")],
      "rationale": "목록 표시 항목 추가 — 화면설계 변경"},
     {"suggestions": [{"title": "조인 성능", "detail": "TB_DELIVERY.ORDER_ID 인덱스를 확인하세요."}]},
     {"scope": "CHANGE", "risk": "LOW",
      "artifacts": {"requirements": ["REQ-DLV-001"], "screens": ["SCR-DLV-001"], "tcs": ["TC-DLV-001"]}})

# ------------------------------------------------------------------ CR-013 주문 목록 50건·금액순
case(cr(13, "주문 목록 한 번에 더 많이, 금액순 정렬", "정산팀",
        "주문 목록이 20건씩이라 넘기기 힘들어요. 50건씩 보이게 하고, 결제금액 큰 순으로도 정렬할 수 있게 해 주세요.",
        "정산 검토 효율", "하", "2026-11-30"),
     intent(["QUERY_CHANGE", "SCREEN_CHANGE"], ["주문 목록", "정렬", "order", "selectOrders", "페이지"]),
     [sql("OrderMapper", "selectOrders", "정렬 조건 분기 추가"),
      src("order/OrderSearchDto.java", "sort 필드 추가", "private String toDate"),
      scr("SCR-ORD-001", "order/list.html", "정렬·건수 선택 추가", "<button type=\"submit\">검색</button>")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-ORD-001"],
      "quotes": [quote("REQ-ORD-001", "최신 주문순으로 20건씩 표시한다.")],
      "rationale": "기준선 표시 건수·정렬 변경"},
     {"suggestions": [{"title": "정렬 컬럼 화이트리스트", "detail": "정렬 파라미터를 ${} 로 넣지 말고 허용 값만 분기하세요(SQL 주입 방지)."}]},
     {"scope": "CHANGE", "risk": "LOW",
      "artifacts": {"requirements": ["REQ-ORD-001"], "screens": ["SCR-ORD-001"], "tcs": ["TC-ORD-001"]}})

# ------------------------------------------------------------------ CR-014 무료배송 기준 3만원
case(cr(14, "무료배송 기준 3만원으로 낮춰 주세요", "영업기획팀",
        "다음 달부터 무료배송 기준을 5만원에서 3만원으로 낮춥니다. 화면에 있는 안내 문구도 모두 바꿔 주세요.",
        "객단가 낮은 상품군 판매 촉진", "상", "2026-11-01"),
     intent(["POLICY_VALUE_CHANGE"], ["무료배송", "배송비", "shipping"], policy="FREE_SHIPPING_AMOUNT", new_policy_value="30000"),
     [src("order/OrderPolicy.java", "FREE_SHIPPING_AMOUNT 50000→30000", "FREE_SHIPPING_AMOUNT = 50_000L"),
      tpl("fragments/layout.html", "공통 푸터 문구 수정", "50,000원"),
      scr("SCR-ORD-002", "order/detail.html", "배송비 안내 문구 수정", "50,000원"),
      scr("SCR-ORD-003", "order/form.html", "혜택 안내 문구 수정", "50,000원"),
      scr("SCR-PRD-001", "product/list.html", "배너 문구 수정", "50,000원")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-ORD-005"],
      "quotes": [quote("REQ-ORD-005", "주문 상품금액이 50,000원 이상이면 배송비를 면제하고")],
      "rationale": "기준선 정책값(50,000원) 변경"},
     {"suggestions": [{"title": "적용 시점 분기", "detail": "적용일 이전 주문의 취소·재계산 시 옛 기준을 쓸지 정해야 합니다."}]},
     {"scope": "CHANGE", "risk": "MEDIUM",
      "artifacts": {"requirements": ["REQ-ORD-005"], "screens": ["SCR-ORD-002", "SCR-ORD-003", "SCR-PRD-001"], "tcs": ["TC-ORD-007", "TC-ORD-008"]}})

# ------------------------------------------------------------------ CR-015 등급 기준 변경 + 이력
case(cr(15, "골드 기준 상향 + 등급 변경 이력", "마케팅팀",
        "골드 기준을 100만원에서 150만원으로 올리고, 기존 회원도 새 기준으로 다시 계산해 주세요. "
        "그리고 등급이 바뀔 때마다 언제 어떻게 바뀌었는지 기록을 남겨서 회원 상세에서 볼 수 있게 해 주세요.",
        "등급 혜택 비용 조정", "상", "2026-12-01"),
     intent(["POLICY_VALUE_CHANGE", "FIELD_ADD", "DATA_MIGRATION"], ["등급", "grade", "골드", "이력", "재산정"],
            policy="GOLD_THRESHOLD", new_policy_value="1500000",
            questions=["재산정으로 강등되는 회원 안내(사전 고지) 필요 여부", "이력 보관 기간"]),
     [src("member/GradeService.java", "GOLD_THRESHOLD 상향, 변경 시 이력 저장", "GOLD_THRESHOLD = 1_000_000L"),
      sql("MemberMapper", "updateGrade", "등급 변경과 이력 저장 트랜잭션"),
      scr("SCR-MBR-002", "member/detail.html", "등급 변경 이력 표 추가", "<dt>등급</dt>"),
      src("member/MemberController.java", "상세에 이력 모델 추가", "public String detail"),
      src("admin/AdminController.java", "일괄 재산정 실행 결과에 강등 건수 표시", "recalculateGrades"),
      new("TABLE", "TB_GRADE_HIST", "등급 변경 이력 테이블 신설"),
      new("SOURCE", J + "member/GradeHistMapper.java", "이력 매퍼 신규"),
      new("SQL", "GradeHistMapper.insertHistory", "이력 저장 SQL 신규")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-MBR-005", "REQ-MBR-002"],
      "quotes": [quote("REQ-MBR-005", "100만원 이상은 골드로 한다."),
                 quote("REQ-MBR-002", "회원 상세 화면에서 기본정보, 등급, 누적 주문금액")],
      "rationale": "기준선 등급 기준 변경 + 상세 표시 항목 추가"},
     {"suggestions": [{"title": "재산정 리허설", "detail": "운영 반영 전 사본 DB에서 강등 대상 수를 먼저 뽑아 영업 확인을 받으세요."}]},
     {"scope": "CHANGE", "risk": "HIGH",
      "artifacts": {"requirements": ["REQ-MBR-002", "REQ-MBR-005"], "screens": ["SCR-MBR-002"], "tcs": ["TC-MBR-003", "TC-MBR-004", "TC-MBR-007"]}})


# ================================================================== 인프라·보안 CR (CR-016~020) — 운영 환경 sample-infra 대상
INF = ROOT / "sample-infra"


def iev(path, pattern, nth=1):
    lines = (INF / path).read_text(encoding="utf-8").splitlines()
    hit = 0
    for i, line in enumerate(lines, start=1):
        if pattern in line:
            hit += 1
            if hit == nth:
                return f"{path}:{i}"
    raise SystemExit(f"pattern not found: {path} :: {pattern}")


def srv(sid, change):
    return {"kind": "SERVER", "target": sid, "change": change, "evidence": iev("inventory.yaml", f"- id: {sid}")}


def comp(cid, change, path=None, pattern=None):
    return {"kind": "COMPONENT", "target": cid, "change": change,
            "evidence": iev(path, pattern) if path else iev("inventory.yaml", f"- id: {cid}")}


def net(rid, change):
    return {"kind": "NETWORK", "target": rid, "change": change, "evidence": iev("inventory.yaml", f"- id: {rid}")}


def infra_intent(types, keywords, components=None, envs=None, severity=None, cves=None, target=None, external=None, questions=None):
    it = intent(types, keywords, external=external, questions=questions)
    it.update({"infraComponents": components or [], "environments": envs or [], "severity": severity, "cves": cves or [],
               "targetVersion": target})
    return it


def kref(doc, path, pattern, use):
    ev_ = None
    for i, line in enumerate((ROOT / path).read_text(encoding="utf-8").splitlines(), start=1):
        if pattern in line:
            ev_ = (i, line.strip())
            break
    assert ev_, (path, pattern)
    return {"docId": doc, "evidence": f"{path}:{ev_[0]}", "quote": ev_[1], "use": use}


CONTRACT_MD = "knowledge/contracts/CON-MAINT-2025.md"
MINUTES_MD = "knowledge/minutes/MIN-2025-11.md"

# ------------------------------------------------------------------ CR-016 내장 Tomcat 취약점 긴급 조치 (보안 · 앱 결합)
case(cr(16, "톰캣 원격 코드 실행 취약점 긴급 조치", "정보보호팀",
        "보안 공지로 내장 Tomcat 원격 코드 실행 취약점(가상 CVE-2026-31337, CVSS 9.8)이 나왔습니다. "
        "운영 웹 서비스에 쓰는 Spring Boot 버전을 패치된 버전으로 올려서 이번 주 안에 조치해 주세요.",
        "고객사 보안 점검 긴급 조치 요구", "상", "2026-10-23"),
     infra_intent(["SECURITY_PATCH"], ["톰캣", "tomcat", "spring boot", "취약점", "보안 패치"], ["TOMCAT_EMBED"],
                  severity="CRITICAL", cves=["CVE-2026-31337"], target="Spring Boot 3.2.x 최신 패치 (같은 메이저)",
                  questions=["패치 버전(3.2.x 최신)에서 다른 의존성 버전 변화 확인 필요"]),
     [file_src("pom.xml", "spring-boot-starter-parent 3.2.5 → 3.2.x 최신 패치 (내장 Tomcat 포함)", "<version>3.2.5</version>"),
      comp("TOMCAT_EMBED", "내장 Tomcat 10.1.20 → 패치 버전 (재빌드로 교체)"),
      srv("PRD-WAS-01", "패치 jar 배포·재기동 (1대씩)"),
      srv("PRD-WAS-02", "패치 jar 배포·재기동 (1대씩)"),
      srv("STG-WAS-01", "검증 환경 선반영·스모크 시험"),
      srv("DEV-ALL-01", "개발 환경 반영")],
     [],
     {"decision": "IN_SCOPE", "requirementIds": ["REQ-SEC-002"],
      "quotes": [quote("REQ-SEC-002", "공지된 보안 취약점 중 심각도 높음 이상은 정기 점검 시간 또는 긴급 변경 절차로 조치한다.")],
      "rationale": "같은 메이저 안의 보안 패치 — 기준선 보안 요구사항 이행이며 계약상 유지보수 범위",
      "knowledgeRefs": [kref("CON-MAINT-2025", CONTRACT_MD, "① 공지된 보안 취약점의 패치와", "보안 패치는 무상 범위")]},
     {"suggestions": [{"title": "의존성 취약점 자동 점검", "detail": "빌드 때 의존성 취약점 점검을 돌리면 내장 라이브러리 공지에 더 빨리 대응할 수 있습니다."}]},
     {"scope": "IN_SCOPE", "risk": "MEDIUM",
      "artifacts": {"requirements": [], "screens": [], "tcs": ["TC-SEC-002"]}})

# ------------------------------------------------------------------ CR-017 인증서 갱신 + 옛 TLS 차단
case(cr(17, "SSL 인증서 갱신하고 옛날 TLS 막아 주세요", "정보보호팀",
        "와일드카드 인증서가 11월 30일에 만료됩니다. 새 인증서로 바꿔 주시고, 보안 점검에서 지적된 TLS 1.0·1.1 접속도 막아 주세요.",
        "연간 보안 점검 지적 사항", "중", "2026-11-15"),
     infra_intent(["SECURITY_PATCH", "INFRA_CONFIG"], ["인증서", "ssl", "tls", "nginx", "보안 점검"], ["CERT_SHOP", "NGINX"],
                  envs=["STG", "PRD"], severity="MEDIUM",
                  questions=["TLS 1.0·1.1 로만 접속하는 구형 단말·제휴사가 있는지 확인 필요", "새 인증서 발급(구매) 일정"]),
     [comp("CERT_SHOP", "와일드카드 인증서 교체 (2026-11-30 만료)", "config/web/nginx.conf", "ssl_certificate "),
      comp("NGINX", "ssl_protocols 를 TLSv1.2 TLSv1.3 으로 제한", "config/web/nginx.conf", "ssl_protocols"),
      srv("PRD-WEB-01", "인증서·설정 반영 후 nginx 재적용 (1대씩)"),
      srv("PRD-WEB-02", "인증서·설정 반영 후 nginx 재적용 (1대씩)"),
      srv("STG-WEB-01", "검증 환경 선반영·접속 시험")],
     [],
     {"decision": "IN_SCOPE", "requirementIds": ["REQ-SEC-001", "REQ-SEC-003"],
      "quotes": [quote("REQ-SEC-001", "외부 구간 통신은 TLS 1.2 이상으로 암호화한다."),
                 quote("REQ-SEC-003", "SSL 인증서는 만료 30일 전까지 갱신한다.")],
      "rationale": "TLS 1.0·1.1 허용은 기준선(REQ-SEC-001) 미충족 하자, 인증서 갱신은 기준선 운영 요구사항 — 인증서 구매비만 고객사 부담",
      "knowledgeRefs": [kref("MIN-2025-11", MINUTES_MD, "TLS 1.2 미만 허용은", "보안 점검 합의 — 무상 조치"),
                        kref("CON-MAINT-2025", CONTRACT_MD, "③ 인증서·라이선스·장비 구매 비용은", "인증서 구매비 고객 부담")]},
     {"suggestions": [{"title": "인증서 체인 확인을 시험에 포함", "detail": "과거 갱신 때 중간 인증서 누락으로 모바일 접속 오류가 있었습니다. 체인 확인을 시험 항목에 넣으세요."}]},
     {"scope": "IN_SCOPE", "risk": "MEDIUM",
      "artifacts": {"requirements": [], "screens": [], "tcs": ["TC-SEC-001", "TC-SEC-003"]}})

# ------------------------------------------------------------------ CR-018 결제대행사 접속 IP 방화벽 허용
case(cr(18, "결제대행사 새 승인 서버 IP 허용 요청", "재무팀",
        "결제대행사(PG)가 11월 1일부터 승인 서버 IP 를 추가한다고 공지했습니다. 운영과 테스트 환경 모두 새 IP 로 나갈 수 있게 방화벽을 열어 주세요.",
        "결제대행사 공지 대응", "상", "2026-10-30"),
     infra_intent(["NETWORK_POLICY"], ["방화벽", "결제대행사", "PG", "승인 서버", "IP"], external=["결제대행사(PG)"],
                  questions=["결제대행사 새 IP 대역·포트 확인 (공문)", "기존 IP 차단 시점"]),
     [net("FW-005", "목적지에 결제대행사 새 승인 서버 IP 추가 (운영)"),
      net("FW-105", "목적지에 결제대행사 테스트 서버 새 IP 추가 (검증)")],
     [],
     {"decision": "IN_SCOPE", "requirementIds": ["REQ-OPR-001"],
      "quotes": [quote("REQ-OPR-001", "외부 연계 기관의 접속 허용(방화벽) 변경은 운영 요청으로 처리한다.")],
      "rationale": "외부 연계 기관 접속 허용 변경 — 기준선 운영 요구사항 범위"},
     {"suggestions": [{"title": "운영·검증 정책 동시 반영", "detail": "과거 검증 환경 정책을 빠뜨려 시험이 하루 늦어진 적이 있습니다. 두 환경을 같은 신청서로 처리하세요."}]},
     {"scope": "IN_SCOPE", "risk": "LOW",
      "artifacts": {"requirements": [], "screens": [], "tcs": ["TC-OPR-001"]}})

# ------------------------------------------------------------------ CR-019 MySQL 8.0 업그레이드 (지원 종료)
case(cr(19, "운영 DB MySQL 8.0 업그레이드", "인프라팀",
        "MySQL 5.7 지원이 끝나 보안 감사에서 지적됐습니다. 운영·검증·개발 DB 를 MySQL 8.0 으로 올려 주세요. 연내 완료가 목표입니다.",
        "지원 종료(EOS) 제품 사용 감사 지적", "중", "2026-12-31"),
     infra_intent(["INFRA_UPGRADE", "DATA_MIGRATION"], ["mysql", "db", "업그레이드", "8.0", "jdbc"], ["MYSQL57", "MYSQL_JDBC"],
                  target="MySQL 8.0 (JDBC 드라이버 8.x)",
                  questions=["MySQL 8 예약어·기본값(sql_mode, 인증 방식) 변경에 걸리는 SQL 점검 범위", "운영 전환 중 짧은 중단(약 10분) 공지·승인"]),
     [comp("MYSQL57", "MySQL 5.7.42 → 8.0 (query_cache 설정 제거, 인증 방식 확인)", "config/db/my.cnf", "query_cache_type"),
      comp("MYSQL_JDBC", "JDBC 드라이버 5.1.49 → 8.x, 드라이버 클래스 com.mysql.cj.jdbc.Driver", "config/was/application-prd.yml", "driver-class-name"),
      srv("PRD-DB-02", "대기 DB 를 먼저 8.0 으로 올리고 복제 확인"),
      srv("PRD-DB-01", "대기로 전환 후 주 DB 업그레이드 (전환 중 짧은 중단)"),
      srv("STG-DB-01", "검증 DB 업그레이드·리허설"),
      srv("DEV-ALL-01", "개발 DB·드라이버 업그레이드"),
      srv("PRD-WAS-01", "JDBC 드라이버 교체·재기동 (1대씩)"),
      srv("PRD-WAS-02", "JDBC 드라이버 교체·재기동 (1대씩)"),
      srv("STG-WAS-01", "JDBC 드라이버 교체"),
      srv("PRD-BAT-01", "JDBC 드라이버 교체 (배치 미수행 시간대)")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-INF-003"],
      "quotes": [quote("REQ-INF-003", "데이터베이스는 MySQL 5.7 을 사용하며")],
      "rationale": "기준선 구성(MySQL 5.7)을 메이저 버전으로 바꾸는 작업 — 계약상 변경, 별도 협의",
      "knowledgeRefs": [kref("CON-MAINT-2025", CONTRACT_MD, "② 운영체제·데이터베이스·미들웨어의 메이저 버전", "메이저 업그레이드는 변경")]},
     {"suggestions": [{"title": "사본 DB 리허설 2회", "detail": "과거 5.6→5.7 때 리허설 1회로 운영 반영이 지연됐습니다. 사본 DB 로 두 번 리허설하고 SQL 호환성 점검 결과를 남기세요."}]},
     {"scope": "CHANGE", "risk": "HIGH",
      "artifacts": {"requirements": ["REQ-INF-003"], "screens": [], "tcs": ["TC-INF-003"]}})

# ------------------------------------------------------------------ CR-020 운영 WAS 1대 증설
case(dict(cr(20, "연말 프로모션 대비 운영 WAS 증설", "영업기획팀",
             "12월 프로모션 때 접속이 크게 늘 것 같습니다. 운영 WAS 를 한 대 더 늘려서 프로모션 시작(12월 18일) 전에 준비해 주세요.",
             "연말 프로모션 트래픽 대비", "중", "2026-12-18"), requestDate="2026-11-23"),
     infra_intent(["INFRA_CAPACITY"], ["was", "증설", "서버", "트래픽"], envs=["PRD"],
                  questions=["서버(가상머신) 자원 발주·준비 기간", "프로모션 후 축소 여부"]),
     [new("SERVER", "PRD-WAS-03", "운영 WAS 신규 구축 (OS·JDK·드라이버 설치, 앱 배포, 모니터링 등록)"),
      comp("NGINX", "upstream 에 was03 추가", "config/web/nginx.conf", "upstream shop_was"),
      srv("PRD-WEB-01", "nginx 설정 반영 (1대씩)"),
      srv("PRD-WEB-02", "nginx 설정 반영 (1대씩)"),
      net("FW-003", "웹 → 새 WAS 8080 허용"),
      net("FW-004", "새 WAS → DB 3306 허용"),
      net("FW-005", "새 WAS → 결제대행사 443 허용")],
     [],
     {"decision": "CHANGE", "requirementIds": ["REQ-INF-001"],
      "quotes": [quote("REQ-INF-001", "운영 환경은 웹 서버 2대, WAS 2대, DB 2대(주·대기 복제)로 이중화하여 구성한다.")],
      "rationale": "기준선 운영 구성(WAS 2대)을 늘리는 작업 — 계약상 변경, 서버 자원 비용은 고객사 부담",
      "knowledgeRefs": [kref("CON-MAINT-2025", CONTRACT_MD, "② 운영체제·데이터베이스·미들웨어의 메이저 버전", "증설은 변경")]},
     {"suggestions": [{"title": "증설 체크리스트", "detail": "방화벽·부하분산·모니터링·배포 스크립트 등록을 체크리스트로 관리하세요. 변경 동결(12/21~) 전에 끝내야 합니다."}]},
     {"scope": "CHANGE", "risk": "MEDIUM",
      "artifacts": {"requirements": ["REQ-INF-001"], "screens": [], "tcs": ["TC-INF-001"]}})


# ================================================================== 출력
KEY = {"SOURCE": "sources", "SQL": "sql", "SCREEN": "screens", "TABLE": "tables", "CODE": "codes",
       "SERVER": "servers", "COMPONENT": "components", "NETWORK": "network"}
FIELDS = [("crId", "CR 번호"), ("title", "제목"), ("requestDate", "요청일"), ("department", "요청 부서"), ("requester", "요청자"),
          ("content", "요청 내용"), ("reason", "요청 사유"), ("desiredDate", "희망 완료일"), ("urgency", "긴급도"), ("attachments", "첨부")]


def write_cr_xlsx(path, data):
    wb = Workbook()
    ws = wb.active
    ws.title = "CR요청서"
    ws.append(["항목", "값", "작성 안내"])
    for c in ws[1]:
        c.font = Font(bold=True)
        c.fill = PatternFill("solid", fgColor="DDE7F3")
    guide = {"crId": "CR-000 형식", "requestDate": "YYYY-MM-DD", "desiredDate": "YYYY-MM-DD", "urgency": "상/중/하",
             "content": "평소 말투로 원하는 것을 적어 주세요", "attachments": "선택"}
    for k, label in FIELDS:
        ws.append([label, data.get(k, ""), guide.get(k, "")])
    dv = DataValidation(type="list", formula1='"상,중,하"', allow_blank=True)
    ws.add_data_validation(dv)
    dv.add("B10")
    ws.column_dimensions["A"].width = 14
    ws.column_dimensions["B"].width = 80
    ws.column_dimensions["C"].width = 30
    for row in ws.iter_rows(min_row=2):
        for c in row:
            c.alignment = Alignment(wrap_text=True, vertical="top")
    wb.save(path)


write_cr_xlsx(CR / "template/cr-input-template.xlsx", {})
evals = {}
for c, it, impacts, excluded, scope, improve, expected in CASES:
    cid = c["crId"]
    (CR / f"cases/{cid}.json").write_text(json.dumps(c, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    write_cr_xlsx(CR / f"cases/{cid}.xlsx", c)
    impacts = [{**i, "newItem": bool(i.get("newItem"))} for i in impacts]
    expected = dict(expected)
    expected["modifyTargets"] = sorted(f"{KEY[i['kind']]}:{i['target']}" for i in impacts if not i["newItem"])
    expected["newTargets"] = sorted(f"{KEY[i['kind']]}:{i['target']}" for i in impacts if i["newItem"])
    gold = {"crId": cid, "intent": it, "trace": {"impacts": impacts, "excluded": excluded}, "scope": scope,
            "improve": improve, "expected": expected}
    (CR / f"gold/{cid}.json").write_text(json.dumps(gold, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    evals[cid] = {k: it[k] for k in ("changeTypes", "keywords", "valueSet", "newValues", "policyConstant")}
    for k in ("infraComponents", "environments", "severity"):
        if k in it:
            evals[cid][k] = it[k]
(CR / "eval/intent-keywords.json").write_text(
    json.dumps({"_note": "평가용 INTENT 가정치 — 실제 LLM 출력으로 교체 예정", "cases": evals}, ensure_ascii=False, indent=2) + "\n",
    encoding="utf-8")
print("CR", len(CASES), "건 생성")
