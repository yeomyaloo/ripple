"""샘플 프로젝트 더미 데이터(data.sql) 생성 — 모두 가상 데이터. 고정 시드라 매번 같은 결과."""
import random
import sys
from datetime import datetime, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "sample-project/src/main/resources/db/data.sql"
rnd = random.Random(20261020)

LAST = "김이박최정강조윤장임한오서신권황안송류홍"
FIRST = ["가람", "나래", "다온", "라온", "마루", "바다", "사랑", "아라", "자람", "하늘", "보람", "새봄", "이슬", "한결", "도담", "누리", "여름", "가을", "겨울", "빛나"]
CATS = ["의류", "식품", "가전", "도서", "생활"]
BASE = datetime(2026, 1, 1)


def q(v):
    if v is None:
        return "NULL"
    if isinstance(v, bool):
        return "TRUE" if v else "FALSE"
    if isinstance(v, (int, float)):
        return str(v)
    return "'" + str(v).replace("'", "''") + "'"


def ts(d):
    return d.strftime("%Y-%m-%d %H:%M:%S")


lines = ["-- 자동 생성: scripts/gen_sample_data.py (가상 데이터, 실존 인물·고객사와 무관)", ""]

codes = [
    ("MEMBER_GRADE", "BRONZE", "브론즈", 1), ("MEMBER_GRADE", "SILVER", "실버", 2), ("MEMBER_GRADE", "GOLD", "골드", 3),
    ("MEMBER_STATUS", "ACTIVE", "정상", 1), ("MEMBER_STATUS", "DORMANT", "휴면", 2), ("MEMBER_STATUS", "WITHDRAWN", "탈퇴", 3),
    ("ORDER_STATUS", "ORDERED", "주문완료", 1), ("ORDER_STATUS", "PAID", "결제완료", 2), ("ORDER_STATUS", "SHIPPING", "배송중", 3),
    ("ORDER_STATUS", "DELIVERED", "배송완료", 4), ("ORDER_STATUS", "CANCELLED", "취소", 5),
    ("PAYMENT_METHOD", "CARD", "신용카드", 1), ("PAYMENT_METHOD", "BANK_TRANSFER", "계좌이체", 2),
    ("DELIVERY_STATUS", "READY", "배송준비", 1), ("DELIVERY_STATUS", "SHIPPING", "배송중", 2), ("DELIVERY_STATUS", "DELIVERED", "배송완료", 3),
]
for g, c, n, s in codes:
    lines.append(f"INSERT INTO TB_COMMON_CODE (GROUP_CODE, CODE, CODE_NAME, SORT_ORDER, USE_YN) VALUES ({q(g)}, {q(c)}, {q(n)}, {s}, TRUE);")
lines.append("")

products = []
for i in range(1, 101):
    cat = CATS[i % len(CATS)]
    price = rnd.choice([5900, 9900, 12900, 19900, 29900, 39900, 49900, 59900, 89900, 129000])
    stock = rnd.randint(0, 200)
    products.append((i, price))
    lines.append(f"INSERT INTO TB_PRODUCT (NAME, CATEGORY, PRICE, STOCK, ON_SALE) VALUES ({q(f'{cat} 상품 {i:03d}')}, {q(cat)}, {price}, {stock}, {q(rnd.random() > 0.05)});")
lines.append("")

member_total = {}
orders = []
for oid in range(1, 1001):
    mid = rnd.randint(1, 1000)
    n_items = rnd.randint(1, 3)
    items = [(rnd.choice(products), rnd.randint(1, 3)) for _ in range(n_items)]
    item_amount = sum(p[1] * qty for p, qty in items)
    status = rnd.choices(["PAID", "SHIPPING", "DELIVERED", "CANCELLED"], [2, 2, 5, 1])[0]
    shipping = 0 if item_amount >= 50000 else 3000
    pay = item_amount + shipping
    when = BASE + timedelta(minutes=rnd.randint(0, 60 * 24 * 280))
    method = rnd.choice(["CARD", "CARD", "BANK_TRANSFER"])
    orders.append((oid, mid, status, item_amount, shipping, pay, method, when, items))
    if status != "CANCELLED":
        member_total[mid] = member_total.get(mid, 0) + pay

for mid in range(1, 1001):
    total = member_total.get(mid, 0)
    grade = "GOLD" if total >= 1_000_000 else "SILVER" if total >= 300_000 else "BRONZE"
    status = rnd.choices(["ACTIVE", "DORMANT", "WITHDRAWN"], [90, 8, 2])[0]
    name = rnd.choice(LAST) + rnd.choice(FIRST)
    joined = BASE - timedelta(days=rnd.randint(0, 900))
    lines.append(
        "INSERT INTO TB_MEMBER (LOGIN_ID, NAME, EMAIL, PHONE, GRADE, STATUS, TOTAL_ORDER_AMOUNT, POINT_BALANCE, JOINED_AT) VALUES "
        f"({q(f'user{mid:04d}')}, {q(name)}, {q(f'user{mid:04d}@example.com')}, {q(f'010-0000-{mid:04d}')}, {q(grade)}, {q(status)}, {total}, {total // 100}, {q(ts(joined))});")
lines.append("")

for oid, mid, status, item_amount, shipping, pay, method, when, items in orders:
    lines.append(
        "INSERT INTO TB_ORDER (MEMBER_ID, STATUS, ITEM_AMOUNT, DISCOUNT_AMOUNT, SHIPPING_FEE, PAY_AMOUNT, PAYMENT_METHOD, COUPON_CODE, ORDERED_AT) VALUES "
        f"({mid}, {q(status)}, {item_amount}, 0, {shipping}, {pay}, {q(method)}, NULL, {q(ts(when))});")
    for (pid, price), qty in items:
        lines.append(f"INSERT INTO TB_ORDER_ITEM (ORDER_ID, PRODUCT_ID, QUANTITY, UNIT_PRICE) VALUES ({oid}, {pid}, {qty}, {price});")
    if status in ("SHIPPING", "DELIVERED"):
        lines.append(
            "INSERT INTO TB_DELIVERY (ORDER_ID, RECEIVER, ADDRESS, TRACKING_NO, STATUS, SHIPPED_AT) VALUES "
            f"({oid}, {q('수령인' + str(mid))}, {q('가상시 가상구 샘플로 ' + str(oid))}, {q(f'TRK{oid:08d}')}, {q(status)}, {q(ts(when + timedelta(days=1)))});")
lines.append("")

for i, (code, rate, mx, reuse) in enumerate([("WELCOME10", 10, 10000, False), ("SPRING5", 5, 5000, True), ("VIP15", 15, 30000, False)]):
    lines.append(f"INSERT INTO TB_COUPON (COUPON_CODE, NAME, DISCOUNT_RATE, MAX_DISCOUNT, EXPIRE_DATE, REUSABLE) VALUES ({q(code)}, {q(code + ' 쿠폰')}, {rate}, {mx}, '2026-12-31', {q(reuse)});")
for i in range(1, 11):
    lines.append(f"INSERT INTO TB_NOTICE (TITLE, CONTENT, WRITER, VIEW_COUNT, CREATED_AT) VALUES ({q(f'공지사항 {i}')}, {q('가상 공지 본문입니다.')}, '관리자', {rnd.randint(0, 500)}, {q(ts(BASE + timedelta(days=i * 20)))});")

OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")
print(f"written {OUT} ({len(lines)} lines)")
