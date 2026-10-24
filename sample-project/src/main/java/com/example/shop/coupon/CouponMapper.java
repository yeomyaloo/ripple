package com.example.shop.coupon;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CouponMapper {
    List<Coupon> selectCoupons();

    Coupon selectCoupon(@Param("couponCode") String couponCode);

    int countUse(@Param("couponCode") String couponCode, @Param("memberId") Long memberId);

    int insertUse(@Param("couponCode") String couponCode, @Param("memberId") Long memberId);
}
