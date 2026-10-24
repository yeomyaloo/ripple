package com.example.shop.point;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PointMapper {
    int insertHistory(PointHistory history);

    int addBalance(@Param("memberId") Long memberId, @Param("amount") int amount);

    List<PointHistory> selectByOrder(@Param("memberId") Long memberId, @Param("orderId") Long orderId);
}
