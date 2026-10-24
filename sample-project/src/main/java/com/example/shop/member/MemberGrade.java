package com.example.shop.member;

public enum MemberGrade {
    BRONZE("브론즈"),
    SILVER("실버"),
    GOLD("골드");

    private final String label;

    MemberGrade(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
