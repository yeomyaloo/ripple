package com.example.shop.member;

public enum MemberStatus {
    ACTIVE("정상"),
    DORMANT("휴면"),
    WITHDRAWN("탈퇴");

    private final String label;

    MemberStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
