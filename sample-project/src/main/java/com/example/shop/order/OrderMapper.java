package com.example.shop.order;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OrderMapper {
    List<Order> selectOrders(OrderSearchDto search);

    int countOrders(OrderSearchDto search);

    Order selectOrder(@Param("orderId") Long orderId);

    List<OrderItem> selectOrderItems(@Param("orderId") Long orderId);

    int insertOrder(Order order);

    int insertOrderItem(OrderItem item);

    int updateStatus(@Param("orderId") Long orderId, @Param("status") String status);

    int addTotalOrderAmount(@Param("memberId") Long memberId, @Param("amount") long amount);
}
