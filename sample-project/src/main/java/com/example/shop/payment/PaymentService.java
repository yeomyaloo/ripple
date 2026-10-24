package com.example.shop.payment;

import com.example.shop.common.BusinessException;
import com.example.shop.order.Order;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PaymentService {
    private final List<PaymentGateway> gateways;

    public PaymentService(List<PaymentGateway> gateways) {
        this.gateways = gateways;
    }

    public String pay(Order order) {
        return gateway(order).approve(order);
    }

    public void refund(Order order) {
        gateway(order).cancel(order);
    }

    private PaymentGateway gateway(Order order) {
        PaymentMethod method;
        switch (order.getPaymentMethod()) {
            case "CARD":
                method = PaymentMethod.CARD;
                break;
            case "BANK_TRANSFER":
                method = PaymentMethod.BANK_TRANSFER;
                break;
            default:
                throw new BusinessException("PAYMENT_METHOD_INVALID", "지원하지 않는 결제수단입니다.");
        }
        for (PaymentGateway g : gateways) {
            if (g.supports(method)) {
                return g;
            }
        }
        throw new BusinessException("PAYMENT_GATEWAY_NOT_FOUND", "결제 대행사를 찾을 수 없습니다.");
    }
}
