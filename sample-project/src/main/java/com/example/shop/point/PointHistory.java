package com.example.shop.point;

import java.time.LocalDateTime;

public class PointHistory {
    private Long pointHistId;
    private Long memberId;
    private Long orderId;
    private int amount;
    private String reason;
    private LocalDateTime createdAt;

    public Long getPointHistId() { return pointHistId; }
    public void setPointHistId(Long pointHistId) { this.pointHistId = pointHistId; }
    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public int getAmount() { return amount; }
    public void setAmount(int amount) { this.amount = amount; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
