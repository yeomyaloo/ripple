package com.example.shop.order;

/** 주문 관련 정책값. */
public final class OrderPolicy {
    /** 주문 취소 가능 기간(일). */
    public static final int CANCEL_LIMIT_DAYS = 7;
    /** 무료배송 기준 금액(원). */
    public static final long FREE_SHIPPING_AMOUNT = 50_000L;
    /** 기본 배송비(원). */
    public static final long SHIPPING_FEE = 3_000L;
    /** 1회 주문 최대 상품 종류 수. */
    public static final int MAX_ORDER_ITEMS = 20;

    private OrderPolicy() {
    }
}
