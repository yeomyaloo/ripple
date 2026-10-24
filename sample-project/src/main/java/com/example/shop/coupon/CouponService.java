package com.example.shop.coupon;

import com.example.shop.common.BusinessException;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class CouponService {
    private final CouponMapper couponMapper;

    public CouponService(CouponMapper couponMapper) {
        this.couponMapper = couponMapper;
    }

    public List<Coupon> list() {
        return couponMapper.selectCoupons();
    }

    /** 쿠폰 적용 후 할인 금액을 돌려준다. */
    public long apply(String couponCode, Long memberId, long itemAmount) {
        Coupon coupon = couponMapper.selectCoupon(couponCode);
        if (coupon == null) {
            throw new BusinessException("COUPON_NOT_FOUND", "쿠폰을 찾을 수 없습니다.");
        }
        if (coupon.getExpireDate().isBefore(LocalDate.now())) {
            throw new BusinessException("COUPON_EXPIRED", "만료된 쿠폰입니다.");
        }
        // 사용 이력(countUse) 확인 없이 바로 기록 — 1회용 쿠폰도 재사용됨
        couponMapper.insertUse(couponCode, memberId);
        long discount = itemAmount * coupon.getDiscountRate() / 100;
        return Math.min(discount, coupon.getMaxDiscount());
    }
}
