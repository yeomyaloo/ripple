# 샘플 프로젝트 — 가상 회원·주문 관리 시스템

Ripple 분석 대상용 **가상** 시스템입니다. 실제 고객사·개인정보와 무관합니다.

- Spring Boot 3 + MyBatis + Thymeleaf + H2(메모리)
- 회원·주문 각 1,000건 더미 데이터 (`src/main/resources/db/data.sql`, `scripts/gen_sample_data.py`로 재생성)
- 분석 실험을 위해 **의도적으로** 넣어 둔 것
  - 회원 등급(BRONZE/SILVER/GOLD)이 enum·switch·SQL CASE·화면·CHECK 제약·공통코드에 하드코딩
  - 정책값(취소 가능 7일, 무료배송 50,000원)이 상수와 화면 문구에 중복
  - 결함: 재고 검증 누락(`StockService`), 쿠폰 재사용 허용(`CouponService`)

실행: `mvn spring-boot:run` → http://localhost:8080
