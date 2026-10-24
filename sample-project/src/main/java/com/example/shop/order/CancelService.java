package com.example.shop.order;

import com.example.shop.common.BusinessException;
import com.example.shop.common.DateUtil;
import com.example.shop.payment.PaymentService;
import com.example.shop.point.PointService;
import com.example.shop.product.StockService;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CancelService {
    private final OrderService orderService;
    private final OrderMapper orderMapper;
    private final StockService stockService;
    private final PointService pointService;
    private final PaymentService paymentService;

    public CancelService(OrderService orderService, OrderMapper orderMapper, StockService stockService,
                         PointService pointService, PaymentService paymentService) {
        this.orderService = orderService;
        this.orderMapper = orderMapper;
        this.stockService = stockService;
        this.pointService = pointService;
        this.paymentService = paymentService;
    }

    public boolean isCancelable(Order order) {
        if (order.getStatus() == OrderStatus.SHIPPING || order.getStatus() == OrderStatus.DELIVERED
                || order.getStatus() == OrderStatus.CANCELLED) {
            return false;
        }
        return DateUtil.daysBetween(order.getOrderedAt(), LocalDateTime.now()) <= OrderPolicy.CANCEL_LIMIT_DAYS;
    }

    @Transactional
    public void cancel(Long orderId) {
        Order order = orderService.get(orderId);
        if (!isCancelable(order)) {
            throw new BusinessException("CANCEL_NOT_ALLOWED", "주문 후 7일 이내, 배송 전 주문만 취소할 수 있습니다.");
        }
        orderMapper.updateStatus(orderId, OrderStatus.CANCELLED.name());
        stockService.restore(order.getItems());
        pointService.revoke(order.getMemberId(), orderId);
        paymentService.refund(order);
    }
}
