"""가상 산출물(xlsx) 생성 — 요구사항 기준선, 화면설계서, 프로그램목록, 테이블정의서, 테스트케이스, RTM.

모두 가상 데이터. 고정 내용이라 재실행해도 같은 결과(셀 내용 기준).
"""
import re
from pathlib import Path

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "sample-project"
OUT = ROOT / "sample-artifacts"
OUT.mkdir(exist_ok=True)

HEAD_FILL = PatternFill("solid", fgColor="DDE7F3")


def save(name, sheet, header, rows, widths=None):
    wb = Workbook()
    ws = wb.active
    ws.title = sheet
    ws.append(header)
    for c in ws[1]:
        c.font = Font(bold=True)
        c.fill = HEAD_FILL
    for r in rows:
        ws.append(list(r))
    for i, w in enumerate(widths or [], start=1):
        ws.column_dimensions[chr(64 + i)].width = w
    for row in ws.iter_rows(min_row=2):
        for c in row:
            c.alignment = Alignment(wrap_text=True, vertical="top")
    wb.properties.creator = "ripple"
    wb.save(OUT / name)
    print("written", OUT / name, len(rows), "rows")


# ---------------------------------------------------------------- 요구사항 기준선 (26 + 비기능 7)
REQS = [
    ("REQ-MBR-001", "회원", "회원 목록 조회", "관리자는 회원 목록을 이름·아이디, 등급, 상태 조건으로 검색하고 20건 단위로 조회할 수 있어야 한다."),
    ("REQ-MBR-002", "회원", "회원 상세 조회", "회원 상세 화면에서 기본정보, 등급, 누적 주문금액, 다음 등급까지 남은 금액, 포인트를 표시한다."),
    ("REQ-MBR-003", "회원", "회원 등록·수정", "관리자는 회원의 아이디, 이름, 이메일, 연락처를 등록하고 수정할 수 있다."),
    ("REQ-MBR-004", "회원", "회원 등급 체계", "회원 등급은 브론즈, 실버, 골드 3단계로 운영한다."),
    ("REQ-MBR-005", "회원", "회원 등급 산정", "등급은 매월 1일 누적 주문금액 기준으로 재산정하며, 30만원 이상은 실버, 100만원 이상은 골드로 한다."),
    ("REQ-MBR-006", "회원", "등급별 혜택", "등급별 할인율은 실버 3%, 골드 5%이며, 포인트 적립률은 브론즈 1%, 실버 2%, 골드 3%로 한다."),
    ("REQ-ORD-001", "주문", "주문 목록 조회", "관리자는 주문 목록을 주문상태와 주문기간으로 검색할 수 있어야 하며, 최신 주문순으로 20건씩 표시한다."),
    ("REQ-ORD-002", "주문", "주문 상세 조회", "주문 상세 화면에서 주문 상품, 상품금액, 할인, 배송비, 결제금액을 표시한다."),
    ("REQ-ORD-003", "주문", "주문 등록", "주문 시 상품 재고를 확인하여 재고가 부족한 상품은 주문할 수 없어야 한다."),
    ("REQ-ORD-004", "주문", "주문 취소", "주문 후 7일 이내이며 배송이 시작되지 않은 주문은 취소할 수 있다."),
    ("REQ-ORD-005", "주문", "배송비 정책", "주문 상품금액이 50,000원 이상이면 배송비를 면제하고, 미만이면 3,000원을 부과한다."),
    ("REQ-ORD-006", "주문", "결제수단", "결제수단은 신용카드와 계좌이체를 지원한다."),
    ("REQ-PRD-001", "상품", "상품 목록 조회", "관리자는 상품 목록을 분류별로 조회하고 가격, 재고, 판매 여부를 확인할 수 있다."),
    ("REQ-PRD-002", "상품", "상품 등록·수정", "관리자는 상품명, 분류, 가격, 재고, 판매 여부를 등록하고 수정할 수 있다."),
    ("REQ-CPN-001", "쿠폰", "쿠폰 조회", "관리자는 쿠폰 코드, 할인율, 최대 할인 금액, 만료일, 재사용 여부를 조회할 수 있다."),
    ("REQ-CPN-002", "쿠폰", "쿠폰 적용", "1회용 쿠폰은 회원당 1회만 사용할 수 있으며, 할인 금액은 쿠폰별 최대 할인 금액을 넘지 않는다."),
    ("REQ-PNT-001", "포인트", "포인트 적립·회수", "결제 완료 시 등급별 적립률로 포인트를 적립하고, 주문 취소 시 적립 포인트를 회수한다."),
    ("REQ-NTC-001", "공지", "공지 목록 조회", "공지사항은 작성일 최신순으로 목록을 표시한다."),
    ("REQ-NTC-002", "공지", "공지 등록", "관리자는 제목, 작성자, 내용을 입력하여 공지사항을 등록할 수 있다."),
    ("REQ-NTC-003", "공지", "공지 상세 조회", "공지 상세 조회 시 조회수를 1 증가시키고 본문을 표시한다."),
    ("REQ-DLV-001", "배송", "배송 목록 조회", "관리자는 배송 상태별로 배송 목록을 조회할 수 있다."),
    ("REQ-STA-001", "통계", "등급별 통계", "통계 화면에서 등급별 회원 수와 주문 금액을 표시한다."),
    ("REQ-STA-002", "통계", "일별 매출 통계", "최근 30일의 일별 주문 건수와 매출 금액을 표시한다."),
    ("REQ-LGN-001", "인증", "로그인 제한", "비밀번호 5회 연속 실패 시 30분간 로그인을 제한한다."),
    ("REQ-LGN-002", "인증", "로그인 이력 보관", "로그인 이력은 90일간 보관 후 삭제한다."),
    ("REQ-COM-001", "공통", "공통코드 관리", "등급·상태·결제수단 등 코드값은 공통코드로 관리한다."),
    # 비기능(인프라·보안·운영) — sample-infra/inventory.yaml 의 구성과 같은 내용
    ("REQ-INF-001", "인프라", "운영 환경 구성", "운영 환경은 웹 서버 2대, WAS 2대, DB 2대(주·대기 복제)로 이중화하여 구성한다."),
    ("REQ-INF-002", "인프라", "실행 환경", "WAS 는 JDK 17 과 Spring Boot 3.2 내장 Tomcat 으로 운영한다."),
    ("REQ-INF-003", "인프라", "데이터베이스", "데이터베이스는 MySQL 5.7 을 사용하며, 주 서버 장애 시 대기 서버로 전환한다."),
    ("REQ-SEC-001", "보안", "전송 구간 암호화", "외부 구간 통신은 TLS 1.2 이상으로 암호화한다."),
    ("REQ-SEC-002", "보안", "보안 취약점 조치", "공지된 보안 취약점 중 심각도 높음 이상은 정기 점검 시간 또는 긴급 변경 절차로 조치한다."),
    ("REQ-SEC-003", "보안", "인증서 관리", "SSL 인증서는 만료 30일 전까지 갱신한다."),
    ("REQ-OPR-001", "운영", "접속 정책 관리", "외부 연계 기관의 접속 허용(방화벽) 변경은 운영 요청으로 처리한다."),
]
save("requirements-baseline.xlsx", "요구사항", ["요구사항ID", "분류", "요구사항명", "요구사항 내용", "기준선 버전"],
     [(a, b, c, d, "v1.0") for a, b, c, d in REQS], [14, 8, 18, 80, 10])

# ---------------------------------------------------------------- 화면설계서 (16)
SCREENS = [
    ("SCR-MBR-001", "회원 목록", "/members", "member/list.html", "REQ-MBR-001", "검색조건(이름·아이디, 등급, 상태), 회원 목록 표"),
    ("SCR-MBR-002", "회원 상세", "/members/{id}", "member/detail.html", "REQ-MBR-002", "기본정보, 등급 배지, 누적 주문금액, 다음 등급까지 금액, 포인트"),
    ("SCR-MBR-003", "회원 등록/수정", "/members/new", "member/form.html", "REQ-MBR-003", "아이디, 이름, 이메일, 연락처, 등급 선택"),
    ("SCR-ORD-001", "주문 목록", "/orders", "order/list.html", "REQ-ORD-001", "상태·기간 검색, 주문 목록 표"),
    ("SCR-ORD-002", "주문 상세", "/orders/{id}", "order/detail.html", "REQ-ORD-002", "주문 금액 내역, 상품 목록, 배송비 안내, 취소 버튼"),
    ("SCR-ORD-003", "주문서 작성", "/orders/new", "order/form.html", "REQ-ORD-003", "회원, 상품, 결제수단, 쿠폰, 혜택 안내"),
    ("SCR-ORD-004", "주문 취소", "/orders/{id}/cancel", "order/cancel.html", "REQ-ORD-004", "취소 확인, 취소 가능 조건 안내"),
    ("SCR-PRD-001", "상품 목록", "/products", "product/list.html", "REQ-PRD-001", "무료배송 배너, 상품 목록 표"),
    ("SCR-PRD-002", "상품 등록/수정", "/products/new", "product/form.html", "REQ-PRD-002", "상품명, 분류, 가격, 재고, 판매 여부"),
    ("SCR-CPN-001", "쿠폰 목록", "/coupons", "coupon/list.html", "REQ-CPN-001", "쿠폰 목록 표"),
    ("SCR-NTC-001", "공지 목록", "/notices", "notice/list.html", "REQ-NTC-001", "공지 목록 표"),
    ("SCR-NTC-002", "공지 등록", "/notices/new", "notice/form.html", "REQ-NTC-002", "제목, 작성자, 내용"),
    ("SCR-NTC-003", "공지 상세", "/notices/{id}", "notice/detail.html", "REQ-NTC-003", "제목, 작성자, 작성일, 조회수, 본문"),
    ("SCR-DLV-001", "배송 목록", "/deliveries", "delivery/list.html", "REQ-DLV-001", "상태 검색, 배송 목록 표"),
    ("SCR-STA-001", "통계 대시보드", "/stats", "stat/dashboard.html", "REQ-STA-001", "등급별 통계 표, 일별 매출 표"),
    ("SCR-LGN-001", "로그인", "/login", "login.html", "REQ-LGN-001", "아이디, 비밀번호, 로그인 제한 안내"),
]
save("screen-design.xlsx", "화면목록", ["화면ID", "화면명", "URL", "템플릿", "관련 요구사항", "주요 항목"], SCREENS,
     [13, 16, 22, 22, 14, 60])

# ---------------------------------------------------------------- 프로그램목록 (Java 소스 전체)
progs = []
java_root = SRC / "src/main/java"
for i, p in enumerate(sorted(java_root.rglob("*.java")), start=1):
    rel = p.relative_to(SRC).as_posix()
    cls = p.stem
    kind = ("컨트롤러" if cls.endswith("Controller") else "서비스" if cls.endswith("Service") else
            "매퍼" if cls.endswith("Mapper") else "설정" if "config" in rel else "모델")
    progs.append((f"PGM-{i:03d}", cls, kind, rel, p.parent.name))
for j, p in enumerate(sorted((SRC / "src/main/resources/mapper").glob("*.xml")), start=len(progs) + 1):
    progs.append((f"PGM-{j:03d}", p.stem + ".xml", "SQL", p.relative_to(SRC).as_posix(), p.stem.replace("Mapper", "").lower()))
save("program-list.xlsx", "프로그램목록", ["프로그램ID", "프로그램명", "유형", "경로", "업무"], progs, [11, 26, 10, 70, 10])

# ---------------------------------------------------------------- 테이블정의서 (DDL 에서)
ddl = (SRC / "src/main/resources/db/schema.sql").read_text(encoding="utf-8")
tables = []
DESC = {"TB_MEMBER": "회원", "TB_PRODUCT": "상품", "TB_ORDER": "주문", "TB_ORDER_ITEM": "주문상품", "TB_COUPON": "쿠폰",
        "TB_COUPON_USE": "쿠폰사용이력", "TB_POINT_HIST": "포인트이력", "TB_NOTICE": "공지사항", "TB_DELIVERY": "배송",
        "TB_COMMON_CODE": "공통코드", "TB_LOGIN_HIST": "로그인이력"}
for m in re.finditer(r"CREATE TABLE (\w+) \((.*?)\n\);", ddl, re.S):
    t = m.group(1)
    for line in m.group(2).splitlines():
        line = line.strip().rstrip(",")
        if not line or line.startswith(("CONSTRAINT", "PRIMARY KEY")):
            continue
        parts = line.split(None, 2)
        tables.append((t, DESC[t], parts[0], parts[1], parts[2] if len(parts) > 2 else ""))
save("table-definition.xlsx", "테이블정의서", ["테이블", "테이블명", "컬럼", "타입", "제약"], tables, [16, 12, 20, 14, 40])

# ---------------------------------------------------------------- 테스트케이스 (34 + 비기능 7)
TCS = [
    ("TC-MBR-001", "REQ-MBR-001", "SCR-MBR-001", "이름·아이디 키워드로 회원 검색"),
    ("TC-MBR-002", "REQ-MBR-001", "SCR-MBR-001", "등급·상태 조건으로 회원 검색"),
    ("TC-MBR-003", "REQ-MBR-002", "SCR-MBR-002", "회원 상세 정보·등급 배지 표시"),
    ("TC-MBR-004", "REQ-MBR-002", "SCR-MBR-002", "다음 등급까지 남은 금액 계산 표시"),
    ("TC-MBR-005", "REQ-MBR-003", "SCR-MBR-003", "회원 신규 등록"),
    ("TC-MBR-006", "REQ-MBR-003", "SCR-MBR-003", "회원 정보 수정"),
    ("TC-MBR-007", "REQ-MBR-005", "", "월 배치 등급 재산정 (경계값 30만/100만원)"),
    ("TC-MBR-008", "REQ-MBR-006", "SCR-ORD-003", "등급별 할인율 적용"),
    ("TC-ORD-001", "REQ-ORD-001", "SCR-ORD-001", "주문 상태·기간 검색"),
    ("TC-ORD-002", "REQ-ORD-002", "SCR-ORD-002", "주문 상세 금액 내역 표시"),
    ("TC-ORD-003", "REQ-ORD-003", "SCR-ORD-003", "정상 주문 등록"),
    ("TC-ORD-004", "REQ-ORD-003", "SCR-ORD-003", "재고 부족 상품 주문 차단"),
    ("TC-ORD-005", "REQ-ORD-004", "SCR-ORD-004", "7일 이내 주문 취소"),
    ("TC-ORD-006", "REQ-ORD-004", "SCR-ORD-004", "기간 경과·배송중 주문 취소 차단"),
    ("TC-ORD-007", "REQ-ORD-005", "SCR-ORD-003", "50,000원 이상 무료배송"),
    ("TC-ORD-008", "REQ-ORD-005", "SCR-ORD-003", "50,000원 미만 배송비 3,000원"),
    ("TC-ORD-009", "REQ-ORD-006", "SCR-ORD-003", "신용카드 결제"),
    ("TC-ORD-010", "REQ-ORD-006", "SCR-ORD-003", "계좌이체 결제"),
    ("TC-PRD-001", "REQ-PRD-001", "SCR-PRD-001", "분류별 상품 목록 조회"),
    ("TC-PRD-002", "REQ-PRD-002", "SCR-PRD-002", "상품 등록·수정"),
    ("TC-CPN-001", "REQ-CPN-001", "SCR-CPN-001", "쿠폰 목록 조회"),
    ("TC-CPN-002", "REQ-CPN-002", "SCR-ORD-003", "쿠폰 할인 적용·최대 할인 한도"),
    ("TC-CPN-003", "REQ-CPN-002", "SCR-ORD-003", "1회용 쿠폰 재사용 차단"),
    ("TC-PNT-001", "REQ-PNT-001", "SCR-ORD-003", "결제 시 등급별 포인트 적립"),
    ("TC-PNT-002", "REQ-PNT-001", "SCR-ORD-004", "취소 시 포인트 회수"),
    ("TC-NTC-001", "REQ-NTC-001", "SCR-NTC-001", "공지 목록 최신순 표시"),
    ("TC-NTC-002", "REQ-NTC-002", "SCR-NTC-002", "공지 등록"),
    ("TC-NTC-003", "REQ-NTC-003", "SCR-NTC-003", "공지 상세·조회수 증가"),
    ("TC-DLV-001", "REQ-DLV-001", "SCR-DLV-001", "배송 상태별 조회"),
    ("TC-STA-001", "REQ-STA-001", "SCR-STA-001", "등급별 회원 수·주문 금액"),
    ("TC-STA-002", "REQ-STA-002", "SCR-STA-001", "최근 30일 일별 매출"),
    ("TC-LGN-001", "REQ-LGN-001", "SCR-LGN-001", "5회 실패 시 30분 잠금"),
    ("TC-LGN-002", "REQ-LGN-002", "", "90일 지난 로그인 이력 삭제"),
    ("TC-COM-001", "REQ-COM-001", "", "공통코드 그룹별 조회·캐시 갱신"),
    ("TC-INF-001", "REQ-INF-001", "", "WAS 1대 중지 시 서비스 유지 (이중화 절체)"),
    ("TC-INF-002", "REQ-INF-002", "", "WAS 기동 후 주요 화면 점검 (스모크 시험)"),
    ("TC-INF-003", "REQ-INF-003", "", "DB 주·대기 전환 후 조회·주문 정상"),
    ("TC-SEC-001", "REQ-SEC-001", "", "TLS 1.0·1.1 접속 차단, TLS 1.2 이상 접속 허용"),
    ("TC-SEC-002", "REQ-SEC-002", "", "보안 패치 후 취약점 재점검 (스캐너)"),
    ("TC-SEC-003", "REQ-SEC-003", "", "인증서 유효기간·체인 확인"),
    ("TC-OPR-001", "REQ-OPR-001", "", "외부 연계 기관 접속 시험 (방화벽 허용 확인)"),
]
save("test-cases.xlsx", "테스트케이스", ["TC ID", "요구사항ID", "화면ID", "테스트명", "기대결과"],
     [(a, b, c, d, "정상 처리") for a, b, c, d in TCS], [12, 14, 13, 40, 12])

# ---------------------------------------------------------------- RTM
REQ_PROGRAMS = {
    "REQ-MBR-001": ["MemberController", "MemberService", "MemberMapper", "MemberMapper.xml"],
    "REQ-MBR-002": ["MemberController", "MemberService", "GradeService", "MemberMapper.xml"],
    "REQ-MBR-003": ["MemberController", "MemberService", "MemberMapper.xml"],
    "REQ-MBR-004": ["MemberGrade"],
    "REQ-MBR-005": ["GradeService", "AdminController", "MemberMapper.xml"],
    "REQ-MBR-006": ["DiscountPolicy", "PointService"],
    "REQ-ORD-001": ["OrderController", "OrderService", "OrderMapper.xml"],
    "REQ-ORD-002": ["OrderController", "OrderService", "OrderMapper.xml"],
    "REQ-ORD-003": ["OrderService", "StockService", "ProductMapper.xml"],
    "REQ-ORD-004": ["CancelService", "OrderPolicy"],
    "REQ-ORD-005": ["OrderService", "OrderPolicy"],
    "REQ-ORD-006": ["PaymentService", "PaymentMethod", "CardPaymentGateway"],
    "REQ-PRD-001": ["ProductController", "ProductService", "ProductMapper.xml"],
    "REQ-PRD-002": ["ProductController", "ProductService", "ProductMapper.xml"],
    "REQ-CPN-001": ["CouponController", "CouponService", "CouponMapper.xml"],
    "REQ-CPN-002": ["CouponService", "CouponMapper.xml"],
    "REQ-PNT-001": ["PointService", "PointMapper.xml"],
    "REQ-NTC-001": ["NoticeController", "NoticeService", "NoticeMapper.xml"],
    "REQ-NTC-002": ["NoticeController", "NoticeService", "NoticeMapper.xml"],
    "REQ-NTC-003": ["NoticeController", "NoticeService", "NoticeMapper.xml"],
    "REQ-DLV-001": ["DeliveryController", "DeliveryService", "DeliveryMapper.xml"],
    "REQ-STA-001": ["StatController", "StatService", "StatMapper.xml"],
    "REQ-STA-002": ["StatController", "StatService", "StatMapper.xml"],
    "REQ-LGN-001": ["LoginController", "LoginService", "LoginHistMapper.xml"],
    "REQ-LGN-002": ["LoginService", "AdminController", "LoginHistMapper.xml"],
    "REQ-COM-001": ["CommonCodeService", "CommonCodeMapper.xml"],
    "REQ-INF-001": [], "REQ-INF-002": [], "REQ-INF-003": [], "REQ-SEC-001": [], "REQ-SEC-002": [], "REQ-SEC-003": [],
    "REQ-OPR-001": ["PaymentService", "CardPaymentGateway"],
}
pid = {name: p for p, name, *_ in progs}
rtm = []
for rid, *_ in REQS:
    scr = sorted({s[0] for s in SCREENS if s[4] == rid} | {t[2] for t in TCS if t[1] == rid and t[2]})
    tcs = [t[0] for t in TCS if t[1] == rid]
    pg = [pid[n] for n in REQ_PROGRAMS[rid]]
    rtm.append((rid, ", ".join(scr), ", ".join(pg), ", ".join(tcs)))
save("rtm.xlsx", "RTM", ["요구사항ID", "화면ID", "프로그램ID", "TC ID"], rtm, [14, 30, 40, 40])
