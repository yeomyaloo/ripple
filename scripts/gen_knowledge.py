"""가상 지식 데이터(knowledge/) 생성 — 과거 CR 이력·용어집·회의록·계약 조항. 모두 가상.

각 문서는 Markdown + YAML 머리말(메타데이터). 규칙은 ripple-spec/knowledge-schema.yaml.
고정 내용이라 다시 실행해도 같은 결과.
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
K = ROOT / "knowledge"

# ------------------------------------------------------------------ 과거 CR 이력
# (제목, 요청 원문, 변경유형, 요구사항, 화면, 실적MD, 위험도, 반영후결함, 회고)
PAST = [
    # 코드값 추가
    ("다이아 등급 신설", "골드 위에 다이아 등급을 추가해 주세요. 연 구매 500만원 이상, 할인 8% 적립 6%.",
     ["CODE_VALUE_ADD", "POLICY_VALUE_CHANGE"], ["REQ-MBR-004", "REQ-MBR-005", "REQ-MBR-006"],
     ["SCR-MBR-001", "SCR-MBR-002", "SCR-MBR-003", "SCR-ORD-003"], 9.5, "HIGH", 2,
     "등급 값이 enum·switch 3곳·통계 SQL CASE·화면 4곳·CHECK 제약·공통코드에 흩어져 있어 화면 배지 1곳 누락으로 결함 발생"),
    ("회원 상태 '휴면예정' 추가", "휴면 전환 30일 전 회원을 '휴면예정' 상태로 표시하고 안내 메일 대상으로 써 주세요.",
     ["CODE_VALUE_ADD"], ["REQ-MBR-001", "REQ-COM-001"], ["SCR-MBR-001", "SCR-MBR-002"], 4.0, "MEDIUM", 1,
     "회원 상태 CHECK 제약 변경을 빠뜨려 운영 반영 때 INSERT 오류"),
    ("배송 상태 '반품접수' 추가", "배송 목록에서 반품 접수 건을 구분해 보고 싶어요. 반품접수 상태를 추가해 주세요.",
     ["CODE_VALUE_ADD"], ["REQ-DLV-001", "REQ-COM-001"], ["SCR-DLV-001"], 3.5, "MEDIUM", 0,
     "배송 상태 enum·CHECK·공통코드·화면 콤보 4곳 동시 수정, 누락 없이 반영"),
    ("결제수단 무통장입금 추가", "무통장입금도 받게 해 주세요. 입금 확인은 관리자가 수동으로 처리합니다.",
     ["CODE_VALUE_ADD"], ["REQ-ORD-006", "REQ-COM-001"], ["SCR-ORD-003", "SCR-ORD-001"], 5.0, "MEDIUM", 1,
     "결제수단 switch 분기 기본값 처리 누락으로 무통장 주문이 카드 대행사로 전송된 결함"),
    ("결제수단 네이버페이 연동", "네이버페이 간편결제를 붙여 주세요. 대행사 계약 완료.",
     ["CODE_VALUE_ADD", "EXTERNAL_INTEGRATION"], ["REQ-ORD-006"], ["SCR-ORD-003"], 11.0, "HIGH", 2,
     "대행사 테스트 환경 일정 지연으로 3 MD 대기, 부분취소 규격 차이로 재작업"),
    ("주문 상태 '부분취소' 추가", "여러 상품 중 일부만 취소할 수 있게 부분취소 상태를 만들어 주세요.",
     ["CODE_VALUE_ADD", "FIELD_ADD"], ["REQ-ORD-001", "REQ-ORD-004"], ["SCR-ORD-001", "SCR-ORD-002", "SCR-ORD-004"],
     12.5, "HIGH", 3, "환불 금액 재계산·포인트 부분 회수 로직이 예상보다 커서 범위 재협의"),
    ("쿠폰 유형 '배송비 쿠폰' 추가", "배송비만 깎아 주는 쿠폰 유형을 추가해 주세요.",
     ["CODE_VALUE_ADD", "FIELD_ADD"], ["REQ-CPN-001", "REQ-CPN-002"], ["SCR-CPN-001", "SCR-ORD-003"], 4.5, "MEDIUM", 0,
     "쿠폰 테이블에 유형 컬럼 추가, 할인 계산 분기 1곳"),
    # 정책값 변경
    ("주문 취소 기한 5일 → 7일", "취소 가능 기간을 7일로 늘려 주세요.",
     ["POLICY_VALUE_CHANGE"], ["REQ-ORD-004"], ["SCR-ORD-004"], 1.0, "LOW", 0,
     "상수 1곳 + 안내 문구 2곳(화면·오류 메시지) 함께 수정"),
    ("무료배송 기준 3만원 → 5만원", "무료배송 기준을 5만원으로 올립니다. 안내 문구도 같이 바꿔 주세요.",
     ["POLICY_VALUE_CHANGE"], ["REQ-ORD-005"], ["SCR-ORD-002", "SCR-ORD-003", "SCR-PRD-001"], 1.5, "MEDIUM", 1,
     "공통 푸터 문구를 빠뜨려 한 화면에 이전 기준이 남은 결함"),
    ("배송비 2,500원 → 3,000원", "기본 배송비를 3,000원으로 조정해 주세요.",
     ["POLICY_VALUE_CHANGE"], ["REQ-ORD-005"], ["SCR-ORD-002", "SCR-ORD-003"], 0.8, "LOW", 0,
     "상수와 안내 문구만 수정"),
    ("로그인 실패 잠금 3회 → 5회", "보안 정책 변경으로 5회 실패 시 잠금으로 바꿔 주세요.",
     ["POLICY_VALUE_CHANGE"], ["REQ-LGN-001"], ["SCR-LGN-001"], 0.6, "LOW", 0, "상수 1곳, 안내 문구 1곳"),
    ("로그인 이력 보관 30일 → 90일", "로그인 이력을 90일간 보관해야 합니다.",
     ["POLICY_VALUE_CHANGE"], ["REQ-LGN-002"], [], 0.7, "LOW", 0, "삭제 배치 기준 상수 변경, 테이블 용량 점검 포함"),
    ("실버 기준 20만원 → 30만원", "실버 등급 기준을 30만원으로 올리고 이번 달 재산정에 반영해 주세요.",
     ["POLICY_VALUE_CHANGE", "DATA_MIGRATION"], ["REQ-MBR-005"], ["SCR-MBR-002", "SCR-MBR-003"], 3.0, "MEDIUM", 1,
     "재산정으로 강등된 회원 문의 대응, 사전 고지 문구 추가 요청이 뒤늦게 들어옴"),
    ("포인트 적립률 조정", "브론즈 적립률을 0.5%에서 1%로 올려 주세요.",
     ["POLICY_VALUE_CHANGE"], ["REQ-MBR-006", "REQ-PNT-001"], ["SCR-ORD-003"], 1.2, "LOW", 0,
     "적립률 switch 1곳과 혜택 안내 문구"),
    ("쿠폰 최대 할인 1만원 → 2만원", "WELCOME 쿠폰 최대 할인 금액을 2만원으로 올려 주세요.",
     ["POLICY_VALUE_CHANGE"], ["REQ-CPN-002"], [], 0.5, "LOW", 0, "쿠폰 데이터 수정만으로 처리, 코드 변경 없음"),
    # 화면·조회
    ("회원 목록에 가입일 정렬", "회원 목록을 가입일 순으로 정렬할 수 있게 해 주세요.",
     ["QUERY_CHANGE", "SCREEN_CHANGE"], ["REQ-MBR-001"], ["SCR-MBR-001"], 1.2, "LOW", 0,
     "정렬 파라미터 화이트리스트 처리"),
    ("주문 목록에 결제수단 필터", "주문 목록에서 결제수단으로 거를 수 있게 해 주세요.",
     ["QUERY_CHANGE", "SCREEN_CHANGE"], ["REQ-ORD-001"], ["SCR-ORD-001"], 1.5, "LOW", 0, "검색 조건 SQL 1곳, 화면 콤보 1곳"),
    ("상품 목록 재고 부족 강조", "재고 10개 미만 상품은 목록에서 빨간색으로 보여 주세요.",
     ["SCREEN_CHANGE"], ["REQ-PRD-001"], ["SCR-PRD-001"], 0.5, "LOW", 0, "화면 조건부 스타일만"),
    ("배송 목록 운송장 검색", "운송장 번호로 배송 건을 찾을 수 있게 해 주세요.",
     ["QUERY_CHANGE", "SCREEN_CHANGE"], ["REQ-DLV-001"], ["SCR-DLV-001"], 1.3, "LOW", 0, "인덱스 추가 포함"),
    ("공지 목록 조회수 정렬", "공지 목록을 조회수 순으로도 볼 수 있게 해 주세요.",
     ["QUERY_CHANGE"], ["REQ-NTC-001"], ["SCR-NTC-001"], 0.8, "LOW", 0, "정렬 조건 분기"),
    ("통계 화면 월별 매출 추가", "일별 말고 월별 매출 표도 보여 주세요.",
     ["QUERY_CHANGE", "SCREEN_CHANGE"], ["REQ-STA-002"], ["SCR-STA-001"], 2.0, "LOW", 0, "집계 SQL 1개 추가"),
    ("회원 상세에 최근 주문 5건", "회원 상세 화면에서 최근 주문 5건을 바로 보고 싶어요.",
     ["SCREEN_CHANGE", "QUERY_CHANGE"], ["REQ-MBR-002"], ["SCR-MBR-002"], 1.8, "LOW", 0, "주문 조회 SQL 재사용"),
    ("회원 목록 이메일 마스킹", "개인정보 보호를 위해 목록에서 이메일을 마스킹해 주세요.",
     ["SCREEN_CHANGE"], ["REQ-MBR-001"], ["SCR-MBR-001"], 0.7, "LOW", 0, "마스킹 유틸 추가"),
    # 신규 기능
    ("위시리스트 기능", "고객이 상품을 찜해 두고 나중에 주문할 수 있게 해 주세요. 관리 화면에서 인기 찜 상품도 보고 싶어요.",
     ["NEW_FEATURE", "FIELD_ADD"], [], ["SCR-PRD-001"], 8.0, "MEDIUM", 1, "테이블 신설 1, 화면 신규 2, 기존 상품 목록 연동"),
    ("상품 리뷰 기능", "구매한 상품에 리뷰를 남기고 관리자가 숨김 처리할 수 있게 해 주세요.",
     ["NEW_FEATURE", "FIELD_ADD"], [], ["SCR-PRD-001"], 10.5, "MEDIUM", 2, "구매 여부 검증·금칙어 처리 추가로 범위 증가"),
    ("주문 엑셀 다운로드", "검색한 주문 목록을 엑셀로 받을 수 있게 해 주세요.",
     ["NEW_FEATURE"], [], ["SCR-ORD-001"], 2.5, "LOW", 0, "엑셀 라이브러리(poi) 의존성 추가, 다운로드 이력 기록"),
    ("회원 목록 엑셀 다운로드", "마케팅 대상자 추출용으로 회원 목록을 엑셀로 내려받게 해 주세요.",
     ["NEW_FEATURE"], [], ["SCR-MBR-001"], 2.8, "LOW", 0, "개인정보 다운로드 사유 입력 추가 요청 반영"),
    ("공지 첨부파일", "공지에 파일을 첨부할 수 있게 해 주세요.",
     ["NEW_FEATURE", "FIELD_ADD"], [], ["SCR-NTC-002", "SCR-NTC-003"], 4.5, "MEDIUM", 1, "파일 확장자 검증 누락 결함"),
    ("공지 예약 게시", "공지를 미리 써 두고 지정 시각에 게시되게 해 주세요.",
     ["NEW_FEATURE", "FIELD_ADD"], [], ["SCR-NTC-001", "SCR-NTC-002"], 3.0, "LOW", 0, "게시 시각 컬럼 + 목록 조건"),
    ("교환 신청 기능", "배송 완료 주문에 대해 교환 신청을 받게 해 주세요.",
     ["NEW_FEATURE", "CODE_VALUE_ADD"], [], ["SCR-ORD-002"], 13.0, "HIGH", 2, "재고·배송·결제 연계로 영향 범위가 넓음"),
    ("알림톡 발송 연동", "주문 완료·배송 출발 시 카카오 알림톡을 보내 주세요.",
     ["NEW_FEATURE", "EXTERNAL_INTEGRATION"], [], [], 7.5, "HIGH", 1, "발송 대행사 템플릿 심사 대기 4일"),
    ("택배사 배송 추적 연동", "운송장으로 택배사 배송 현황을 조회해 화면에 보여 주세요.",
     ["NEW_FEATURE", "EXTERNAL_INTEGRATION"], [], ["SCR-DLV-001"], 6.5, "HIGH", 1, "택배사별 응답 형식 차이"),
    ("정기 할인 쿠폰 자동 발급", "매월 1일 골드 회원에게 쿠폰을 자동 발급해 주세요.",
     ["NEW_FEATURE"], [], [], 3.5, "MEDIUM", 0, "배치 신설, 등급 조회 재사용"),
    # 결함
    ("포인트 중복 적립", "같은 주문에 포인트가 두 번 쌓이는 경우가 있어요.",
     ["DEFECT_FIX"], ["REQ-PNT-001"], [], 1.0, "MEDIUM", 0, "결제 재시도 시 적립 중복 — 주문 기준 멱등 처리"),
    ("쿠폰 만료일 검증 누락", "만료된 쿠폰이 적용됩니다.",
     ["DEFECT_FIX"], ["REQ-CPN-002"], [], 0.5, "LOW", 0, "만료일 비교 조건 추가"),
    ("취소 후 재고 미복구", "주문을 취소해도 재고가 돌아오지 않아요.",
     ["DEFECT_FIX"], ["REQ-ORD-004"], [], 0.8, "MEDIUM", 0, "취소 트랜잭션에 재고 복구 호출 누락"),
    ("통계 등급별 금액 오류", "등급별 통계에 취소 주문 금액이 포함됩니다.",
     ["DEFECT_FIX"], ["REQ-STA-001"], ["SCR-STA-001"], 0.6, "LOW", 0, "집계 SQL 조건 추가"),
    ("동시 주문 재고 음수", "인기 상품에 동시 주문이 몰리면 재고가 마이너스가 됩니다.",
     ["DEFECT_FIX"], ["REQ-ORD-003"], [], 1.5, "MEDIUM", 0, "조건부 UPDATE(STOCK >= 수량)로 차감"),
    ("로그인 잠금 해제 안 됨", "30분이 지나도 잠금이 풀리지 않아요.",
     ["DEFECT_FIX"], ["REQ-LGN-001"], [], 0.4, "LOW", 0, "시각 비교 타임존 오류"),
    # 데이터 이관
    ("등급 재산정 일괄 실행", "기준 변경 후 전체 회원 등급을 다시 계산하고 결과 리포트를 주세요.",
     ["DATA_MIGRATION"], ["REQ-MBR-005"], [], 2.5, "MEDIUM", 0, "사본 DB 리허설 후 운영 반영"),
    # 초안(색인 제외 확인용)
    ("[초안] 멤버십 유료 구독", "유료 멤버십(월 구독) 도입 검토 — 아직 확정 아님.",
     ["NEW_FEATURE"], [], [], 0, "HIGH", 0, "검토 중"),
    ("[초안] 포인트 유효기간 도입", "포인트 1년 유효기간 도입 검토 — 법무 확인 전.",
     ["POLICY_VALUE_CHANGE", "DATA_MIGRATION"], ["REQ-PNT-001"], [], 0, "MEDIUM", 0, "검토 중"),
    # 인프라·보안 (PCR-2025-043~) — 초안 뒤에 붙여 기존 번호를 유지
    ("Spring Boot 보안 패치 (내장 Tomcat 취약점)", "내장 Tomcat 원격 코드 실행 취약점 공지 — Spring Boot 를 같은 메이저의 최신 패치 버전으로 올려 주세요.",
     ["SECURITY_PATCH"], ["REQ-SEC-002", "REQ-INF-002"], [], 3.0, "MEDIUM", 0,
     "운영 WAS 2대를 한 대씩 재기동해 중단 없이 반영. 재빌드 후 전체 화면 스모크 시험을 빠뜨리면 안 됨(검증 환경 회귀 1.5 MD)"),
    ("OpenSSL 긴급 보안 패치", "OpenSSL 취약점 공지에 따라 웹 서버 OpenSSL 을 패치해 주세요.",
     ["SECURITY_PATCH"], ["REQ-SEC-002"], [], 1.5, "LOW", 0, "웹 서버 2대 순차 적용, nginx 재시작만 필요"),
    ("SSL 인증서 연간 갱신", "와일드카드 인증서가 다음 달 만료됩니다. 새 인증서로 교체해 주세요.",
     ["INFRA_CONFIG"], ["REQ-SEC-003"], [], 0.8, "LOW", 1, "중간 인증서(체인) 누락으로 일부 모바일 단말 접속 오류 — 체인 확인 시험 필수"),
    ("결제대행사 접속 IP 추가 허용", "결제대행사 승인 서버 IP 가 추가됩니다. 방화벽 허용 부탁드립니다.",
     ["NETWORK_POLICY"], ["REQ-OPR-001"], [], 0.5, "LOW", 0, "운영과 검증 방화벽을 같이 바꾸지 않아 검증 환경 시험이 하루 지연"),
    ("MySQL 5.6 → 5.7 업그레이드", "MySQL 5.6 지원 종료 — 운영·검증 DB 를 5.7 로 올려 주세요.",
     ["INFRA_UPGRADE", "DATA_MIGRATION"], ["REQ-INF-003"], [], 14.0, "HIGH", 2,
     "예약어·기본 sql_mode 변경으로 SQL 2건 오류, 리허설을 한 번만 해 운영 반영이 1시간 넘게 지연 — 사본 DB 리허설 2회 권장"),
    ("운영 웹 서버 1대 증설", "접속자 증가로 운영 웹 서버를 1대 늘려 주세요.",
     ["INFRA_CAPACITY"], ["REQ-INF-001"], [], 5.5, "MEDIUM", 0, "방화벽·부하분산·모니터링 등록을 체크리스트로 관리해 누락 없음. 서버 자원 발주 기간 2주"),
    ("JDK 마이너 업데이트 (보안)", "JDK 보안 업데이트 공지 — 17.0.6 을 17.0.8 로 올려 주세요.",
     ["SECURITY_PATCH"], ["REQ-INF-002"], [], 2.0, "LOW", 0, "WAS·배치 함께 적용. 배치 서버는 단독이라 배치가 돌지 않는 시간대에 작업"),
]

GLOSSARY = [
    ("회원 등급", ["등급", "멤버십 등급", "브론즈", "실버", "골드", "VIP", "다이아"], ["MemberGrade", "GRADE", "CK_MEMBER_GRADE", "MEMBER_GRADE"], ["SCR-MBR-001", "SCR-MBR-002", "SCR-MBR-003"]),
    ("회원 상태", ["정상", "휴면", "탈퇴", "휴면예정"], ["MemberStatus", "STATUS", "CK_MEMBER_STATUS"], ["SCR-MBR-001"]),
    ("주문 상태", ["주문완료", "결제완료", "배송중", "배송완료", "취소", "부분취소"], ["OrderStatus", "CK_ORDER_STATUS"], ["SCR-ORD-001", "SCR-ORD-002"]),
    ("결제수단", ["카드", "신용카드", "계좌이체", "간편결제", "카카오페이", "네이버페이", "무통장"], ["PaymentMethod", "PAYMENT_METHOD", "CK_PAYMENT_METHOD", "PaymentGateway"], ["SCR-ORD-003"]),
    ("배송 상태", ["배송준비", "배송중", "배송완료", "반품"], ["DeliveryStatus", "CK_DELIVERY_STATUS"], ["SCR-DLV-001"]),
    ("취소 기한", ["취소 가능 기간", "취소 기간", "며칠 안에 취소"], ["CANCEL_LIMIT_DAYS", "CancelService", "OrderPolicy"], ["SCR-ORD-004"]),
    ("무료배송 기준", ["무료배송", "배송비 면제", "얼마 이상 무료"], ["FREE_SHIPPING_AMOUNT", "OrderPolicy"], ["SCR-ORD-002", "SCR-ORD-003", "SCR-PRD-001"]),
    ("배송비", ["택배비", "배송료"], ["SHIPPING_FEE", "OrderPolicy"], ["SCR-ORD-002"]),
    ("등급 할인", ["회원 할인", "등급별 할인율"], ["DiscountPolicy", "gradeDiscountRate"], ["SCR-ORD-003"]),
    ("포인트 적립", ["적립금", "마일리지", "적립률"], ["PointService", "earnRate", "TB_POINT_HIST"], ["SCR-ORD-003"]),
    ("쿠폰", ["할인쿠폰", "1회용 쿠폰", "쿠폰 재사용"], ["CouponService", "TB_COUPON", "TB_COUPON_USE"], ["SCR-CPN-001"]),
    ("재고", ["재고 수량", "품절", "재고 부족"], ["StockService", "STOCK", "checkStock"], ["SCR-PRD-001"]),
    ("공지", ["공지사항", "알림 글", "상단 고정"], ["Notice", "TB_NOTICE", "NoticeService"], ["SCR-NTC-001", "SCR-NTC-002", "SCR-NTC-003"]),
    ("로그인 잠금", ["비밀번호 오류", "계정 잠김", "로그인 제한"], ["MAX_FAIL_COUNT", "LoginService"], ["SCR-LGN-001"]),
    ("로그인 이력", ["접속 기록", "로그인 기록", "보관 기간"], ["LOGIN_HIST_RETENTION_DAYS", "TB_LOGIN_HIST"], []),
    ("통계", ["대시보드", "매출 통계", "등급별 통계"], ["StatMapper", "selectGradeStats", "selectDailySales"], ["SCR-STA-001"]),
    ("엑셀 다운로드", ["엑셀", "내려받기", "다운로드"], ["poi", "pom.xml", "ExcelWriter"], []),
    ("정기배송", ["구독", "정기 주문", "자동 주문"], ["subscription", "TB_SUBSCRIPTION"], ["SCR-ORD-003"]),
    ("공통코드", ["코드 관리", "코드값"], ["TB_COMMON_CODE", "CommonCodeService"], []),
    ("연락처", ["전화번호", "휴대폰 번호"], ["PHONE", "phone"], ["SCR-MBR-001"]),
    ("이중화", ["다중화", "절체", "한 대씩 작업", "무중단"], ["group", "PRD-WAS", "PRD-WEB", "replica"], []),
    ("점검 시간", ["정기 점검", "작업 시간", "야간 작업", "서비스 중단"], ["maintenance", "regularWindow", "emergencyWindow"], []),
    ("보안 취약점", ["취약점", "보안 패치", "CVE", "보안 점검"], ["SECURITY_PATCH", "severity", "cve"], []),
]

MINUTES = [
    ("MIN-2025-07", "2025-07-18", "등급 체계 개편 협의 회의록",
     """## 참석
가상고객사 마케팅팀, 운영팀 / 수행사 PM, 개발 리더 (모두 가상)

## 논의
- 등급 추가 요청이 반복되어 등급 값을 공통코드 기준으로 일원화하는 방안을 검토하기로 함.
- 등급 추가 1건당 수정 위치가 10곳 이상이라는 점을 고객사에 설명함. 과거 다이아 등급 신설 시 화면 배지 누락 결함 사례 공유.
- 합의: 등급 체계 변경은 기준선 요구사항 변경(유상)으로 처리한다.

## 후속
- 등급 정책 테이블화는 차기 고도화 과제로 별도 견적.
"""),
    ("MIN-2025-10", "2025-10-02", "결제수단 추가 운영 기준 회의록",
     """## 논의
- 간편결제 추가 시 대행사 테스트 환경 일정이 전체 일정을 좌우함. 외부 연계 작업은 범위 밖 별도 협의로 표기하기로 함.
- 부분취소 지원 여부는 대행사별로 다르므로 CR 접수 시 반드시 확인 사항에 포함한다.
- 합의: 결제수단 추가는 신규 개발(유상), 대행사 연동 공수는 별도 산정.
"""),
    ("MIN-2025-11", "2025-11-14", "연간 보안 점검 결과 조치 협의 회의록",
     """## 참석
가상고객사 정보보호팀, 인프라팀 / 수행사 PM, 인프라 담당 (모두 가상)

## 논의
- 보안 점검에서 운영 웹 서버가 TLS 1.0·1.1 접속을 허용하는 것이 지적됨.
- 합의: TLS 1.2 미만 허용은 기준선(REQ-SEC-001) 미충족으로 보고 무상 조치한다.
- 합의: 인증서 구매 비용은 고객사가 부담하고, 교체 작업은 수행사가 한다.
- 보안 긴급 패치는 변경관리위원회 긴급 승인 후 평일 야간에 작업할 수 있다.
"""),
    ("MIN-2026-03", "2026-03-19", "1분기 운영 정기 회의록",
     """## 논의
- 택배사 배송 조회 장애(INC-2026-008) 재발 방지: 외부 연계 규격 변경 공지는 운영팀이 받아 수행사에 전달한다.
- 연말(12/21~1/4)은 결산·프로모션으로 운영 변경을 동결한다. 보안 긴급 조치만 예외로 한다.
- 합의: 운영 반영 요청은 희망일 2주 전까지 접수한다. 그보다 늦으면 긴급 변경 여부를 따로 협의한다.
"""),
    ("MIN-2026-06", "2026-06-25", "하반기 인프라 계획 협의 회의록",
     """## 논의
- 보안 점검 지적(MySQL 5.7 지원 종료)에 따라 연내 DB 업그레이드를 추진한다. 비용 협의는 변경으로 진행한다.
- 연말 프로모션 트래픽 대비 WAS 증설을 검토한다. 서버 자원은 고객사가 준비하며 발주에 2주가 걸린다.
- 합의: 인프라 증설·메이저 업그레이드는 변경(유상), 보안 패치는 유지보수(무상)로 처리한다.
"""),
]

CONTRACTS = []
CONTRACT = ("CON-MAINT-2025", "2025-01-02", "유지보수 계약 범위 조항 (발췌, 가상)",
            """## 제5조 (하자보수)
① 수행사는 인수일로부터 12개월간 요구사항 기준선을 충족하지 못하는 결함을 무상으로 보수한다.
② 기준선에 정의된 기능의 오동작은 하자로 보며, 추가 비용을 청구하지 않는다.

## 제6조 (변경 요청)
① 기준선 요구사항의 내용을 바꾸는 요청은 변경으로 보고, 소요 공수를 산정하여 별도 협의한다.
② 기준선에 없는 기능의 추가는 신규 개발로 보며, 견적을 거쳐 진행한다.
③ 외부 기관·대행사 연계 작업의 공수는 상대방 일정과 규격에 따라 별도 협의한다.

## 제7조 (공수 산정)
① 변경·신규 공수는 영향 분석 결과를 근거로 산정하며, 단가는 계약 단가표를 따른다.

## 제8조 (보안·인프라 작업)
① 공지된 보안 취약점의 패치와 설정 강화(같은 메이저 버전 안의 갱신)는 유지보수 범위로 보며, 추가 비용을 청구하지 않는다.
② 운영체제·데이터베이스·미들웨어의 메이저 버전 업그레이드와 서버 증설 등 기준선 구성을 바꾸는 작업은 변경으로 보고 별도 협의한다.
③ 인증서·라이선스·장비 구매 비용은 고객사가 부담한다.
④ 운영 서비스 중단이 필요한 작업은 정기 점검 시간에 수행하며, 고객사의 사전 승인을 받는다.
⑤ 운영 점검 시간(야간·휴일) 작업은 계약 단가표의 야간·휴일 할증을 적용한다.
""")
CONTRACTS.append(CONTRACT)
CONTRACTS.append(("CON-SLA-2025", "2025-01-02", "서비스 수준 협약(SLA) 발췌 (가상)", """## 장애 등급과 대응
| 등급 | 기준 | 최초 대응 | 복구 목표 |
|---|---|---|---|
| 1등급 | 전체 서비스 중단·결제 불가 | 30분 | 4시간 |
| 2등급 | 주요 기능 장애(주문·결제 일부) | 1시간 | 8시간 |
| 3등급 | 일부 화면·통계 오류 | 4시간 | 3영업일 |

## 서비스 가용성
- 월 가용률 99.5% 이상 (정기 점검 시간 제외)
- 정기 점검 시간 외 계획된 중단은 가용률에서 빼지 않는다.

## 변경 관리
- 운영 변경은 변경관리위원회 승인 후 정기 점검 시간에 반영한다.
- 보안 긴급 조치는 긴급 승인 후 평일 야간에 반영할 수 있다.
"""))
CONTRACTS.append(("CON-RATE-2025", "2025-01-02", "계약 단가표 (가상)", """## 역할별 단가 (MD당, 부가세 별도)
| 역할 | 역할 ID | 단가(원) |
|---|---|---|
| 개발 | DEV | 550,000 |
| 테스트 | QA | 450,000 |
| PM·산출물 | PM | 650,000 |
| 인프라 | INFRA | 600,000 |

## 할증
- 운영 점검 시간(야간·휴일) 작업: 단가의 50% 가산
- 긴급 변경(접수 후 3영업일 안 반영): 단가의 20% 가산

## 비고
- 인증서·라이선스·장비 구매 비용은 단가에 포함하지 않는다(고객사 부담).
"""))

CONTRACTS.append(("CON-PHASE2-2026", "2026-03-02", "2차 고도화 사업 정액 계약 조항 (발췌, 가상)", """## 제3조 (계약 금액)
① 이 사업은 총액이 정해진 정액 계약이며, 계약 금액은 사업 기간 중 바꾸지 않는다.
② 과업 범위는 2차 고도화 기능 목록(phase2-backlog)과 그 우선순위를 따른다.

## 제9조 (과업 변경)
① 발주자가 과업의 변경·추가를 요청하면, 수행사는 추가 금액을 청구하지 않고 아직 착수하지 않은 기능의 삭감 또는 다음 사업으로의 이관으로 공수를 맞추는 조정안을 제시한다.
② 조정 대상은 우선순위가 '필수'가 아니고 진행 상태가 '미착수'인 기능으로 한다. 개발 중이거나 완료된 기능은 조정 대상에서 뺀다.
③ 변경·추가 요청과 같은 업무 영역의 기능은 함께 바뀔 수 있으므로 조정 대상에서 뺀다.
④ 조정안은 양측 PM 이 합의하여 확정하며, 확정된 조정은 과업 변경 확인서로 남긴다.
"""))


def fm(meta):
    lines = ["---"]
    for k, v in meta.items():
        if isinstance(v, list):
            lines.append(f"{k}: [{', '.join(str(x) for x in v)}]")
        elif isinstance(v, str) and (":" in v or v.startswith("[")):
            lines.append(f'{k}: "{v}"')
        else:
            lines.append(f"{k}: {v}")
    lines.append("---")
    return "\n".join(lines)


def main():
    for sub in ("past-crs", "glossary", "minutes", "contracts"):
        (K / sub).mkdir(parents=True, exist_ok=True)
        for old in (K / sub).glob("*.md"):
            old.unlink()

    for i, (title, req, types, reqs, screens, md, risk, defects, lesson) in enumerate(PAST, start=1):
        doc_id = f"PCR-2025-{i:03d}"
        draft = title.startswith("[초안]")
        month = (i % 12) + 1
        meta = {
            "id": doc_id, "type": "past-cr", "status": "draft" if draft else "approved", "baseline": "v1.0",
            "updated": f"2025-{month:02d}-{(i % 27) + 1:02d}", "title": title, "changeTypes": types,
            "requirementIds": reqs, "screens": screens, "actualMd": md if not draft else "null",
            "risk": risk, "defectsAfter": defects,
        }
        body = f"""# {doc_id} {title}

## 요청
{req}

## 처리 결과
- 실제 투입: {md if not draft else '[확인 필요]'} MD
- 위험도(사후 평가): {risk}
- 반영 후 결함: {defects}건

## 회고
{lesson}
"""
        (K / "past-crs" / f"{doc_id}.md").write_text(fm(meta) + "\n\n" + body, encoding="utf-8")

    for i, (term, aliases, codes, screens) in enumerate(GLOSSARY, start=1):
        doc_id = f"GLS-{i:03d}"
        meta = {"id": doc_id, "type": "glossary", "status": "approved", "baseline": "v1.0", "updated": "2025-06-30",
                "title": term, "aliases": aliases, "codeTokens": codes, "screens": screens}
        body = f"""# {term}

- 업무에서 부르는 말: {', '.join(aliases)}
- 코드·DB 용어: {', '.join(codes)}
- 관련 화면: {', '.join(screens) if screens else '-'}
"""
        (K / "glossary" / f"{doc_id}.md").write_text(fm(meta) + "\n\n" + body, encoding="utf-8")

    for doc_id, date, title, body in MINUTES:
        meta = {"id": doc_id, "type": "minutes", "status": "approved", "baseline": "v1.0", "updated": date, "title": title}
        (K / "minutes" / f"{doc_id}.md").write_text(fm(meta) + "\n\n# " + title + "\n\n" + body, encoding="utf-8")

    for doc_id, date, title, body in CONTRACTS:
        meta = {"id": doc_id, "type": "contract", "status": "approved", "baseline": "v1.0", "updated": date, "title": title}
        (K / "contracts" / f"{doc_id}.md").write_text(fm(meta) + "\n\n# " + title + "\n\n" + body, encoding="utf-8")

    # knowledge/README.md 는 gen_docs.py 가 쓴다 (문서 종류 전체 목록)
    print("knowledge:", len(PAST), "past-crs,", len(GLOSSARY), "glossary,", len(MINUTES), "minutes,", len(CONTRACTS), "contracts")


if __name__ == "__main__":
    main()
