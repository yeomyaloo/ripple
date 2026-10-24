package com.example.shop.order;

import com.example.shop.common.BusinessException;
import com.example.shop.coupon.CouponService;
import com.example.shop.discount.DiscountPolicy;
import com.example.shop.member.Member;
import com.example.shop.member.MemberService;
import com.example.shop.payment.PaymentService;
import com.example.shop.point.PointService;
import com.example.shop.product.StockService;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {
    private final OrderMapper orderMapper;
    private final MemberService memberService;
    private final DiscountPolicy discountPolicy;
    private final CouponService couponService;
    private final PointService pointService;
    private final StockService stockService;
    private final PaymentService paymentService;

    public OrderService(OrderMapper orderMapper, MemberService memberService, DiscountPolicy discountPolicy,
                        CouponService couponService, PointService pointService, StockService stockService,
                        PaymentService paymentService) {
        this.orderMapper = orderMapper;
        this.memberService = memberService;
        this.discountPolicy = discountPolicy;
        this.couponService = couponService;
        this.pointService = pointService;
        this.stockService = stockService;
        this.paymentService = paymentService;
    }

    public List<Order> search(OrderSearchDto search) {
        return orderMapper.selectOrders(search);
    }

    public int count(OrderSearchDto search) {
        return orderMapper.countOrders(search);
    }

    public Order get(Long orderId) {
        Order order = orderMapper.selectOrder(orderId);
        if (order == null) {
            throw new BusinessException("ORDER_NOT_FOUND", "주문을 찾을 수 없습니다.");
        }
        order.setItems(orderMapper.selectOrderItems(orderId));
        return order;
    }

    @Transactional
    public Long placeOrder(OrderRequest request) {
        if (request.getItems().size() > OrderPolicy.MAX_ORDER_ITEMS) {
            throw new BusinessException("TOO_MANY_ITEMS", "한 번에 주문할 수 있는 상품 종류를 초과했습니다.");
        }
        Member member = memberService.get(request.getMemberId());
        stockService.checkStock(request.getItems());

        long itemAmount = 0;
        for (OrderItem item : request.getItems()) {
            itemAmount += item.getUnitPrice() * item.getQuantity();
        }
        long discount = discountPolicy.gradeDiscount(member.getGrade(), itemAmount);
        if (request.getCouponCode() != null && !request.getCouponCode().isBlank()) {
            discount += couponService.apply(request.getCouponCode(), member.getMemberId(), itemAmount);
        }
        long shippingFee = itemAmount >= OrderPolicy.FREE_SHIPPING_AMOUNT ? 0 : OrderPolicy.SHIPPING_FEE;

        Order order = new Order();
        order.setMemberId(member.getMemberId());
        order.setStatus(OrderStatus.ORDERED);
        order.setItemAmount(itemAmount);
        order.setDiscountAmount(discount);
        order.setShippingFee(shippingFee);
        order.setPayAmount(itemAmount - discount + shippingFee);
        order.setPaymentMethod(request.getPaymentMethod());
        order.setCouponCode(request.getCouponCode());
        order.setOrderedAt(LocalDateTime.now());
        orderMapper.insertOrder(order);
        for (OrderItem item : request.getItems()) {
            item.setOrderId(order.getOrderId());
            orderMapper.insertOrderItem(item);
        }
        stockService.decrease(request.getItems());
        paymentService.pay(order);
        orderMapper.updateStatus(order.getOrderId(), OrderStatus.PAID.name());
        orderMapper.addTotalOrderAmount(member.getMemberId(), order.getPayAmount());
        pointService.earn(member, order.getOrderId(), order.getPayAmount());
        return order.getOrderId();
    }
}
