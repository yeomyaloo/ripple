package com.example.shop.payment;

import com.example.shop.order.Order;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** 가상 카드 결제 대행 (외부 연계 모의). */
@Component
public class CardPaymentGateway implements PaymentGateway {
    @Override
    public boolean supports(PaymentMethod method) {
        return method == PaymentMethod.CARD || method == PaymentMethod.BANK_TRANSFER;
    }

    @Override
    public String approve(Order order) {
        return "APV-" + UUID.randomUUID();
    }

    @Override
    public void cancel(Order order) {
        // 모의 취소
    }
}
