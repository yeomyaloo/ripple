package com.example.shop.delivery;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface DeliveryMapper {
    List<Delivery> selectDeliveries(@Param("status") String status);

    Delivery selectByOrder(@Param("orderId") Long orderId);

    int updateStatus(@Param("deliveryId") Long deliveryId, @Param("status") String status);
}
