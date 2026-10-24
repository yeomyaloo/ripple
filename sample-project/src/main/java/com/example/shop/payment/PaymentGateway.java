package com.example.shop.payment;

import com.example.shop.order.Order;

public interface PaymentGateway {
    boolean supports(PaymentMethod method);

    String approve(Order order);

    void cancel(Order order);
}
