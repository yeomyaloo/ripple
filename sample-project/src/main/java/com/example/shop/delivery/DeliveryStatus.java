package com.example.shop.delivery;

public enum DeliveryStatus {
    READY("배송준비"),
    SHIPPING("배송중"),
    DELIVERED("배송완료");

    private final String label;

    DeliveryStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
