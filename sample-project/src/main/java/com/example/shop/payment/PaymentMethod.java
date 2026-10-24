package com.example.shop.payment;

public enum PaymentMethod {
    CARD("신용카드"),
    BANK_TRANSFER("계좌이체");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
