package com.example.shop.order;

import java.util.ArrayList;
import java.util.List;

public class OrderRequest {
    private Long memberId;
    private String paymentMethod;
    private String couponCode;
    private List<OrderItem> items = new ArrayList<>();

    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public String getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }
    public String getCouponCode() { return couponCode; }
    public void setCouponCode(String couponCode) { this.couponCode = couponCode; }
    public List<OrderItem> getItems() { return items; }
    public void setItems(List<OrderItem> items) { this.items = items; }
}
