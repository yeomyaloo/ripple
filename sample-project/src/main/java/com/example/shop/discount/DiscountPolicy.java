package com.example.shop.discount;

import com.example.shop.member.MemberGrade;
import org.springframework.stereotype.Component;

@Component
public class DiscountPolicy {

    /** 등급별 할인율(%). */
    public int gradeDiscountRate(MemberGrade grade) {
        switch (grade) {
            case BRONZE:
                return 0;
            case SILVER:
                return 3;
            case GOLD:
                return 5;
            default:
                return 0;
        }
    }

    public long gradeDiscount(MemberGrade grade, long itemAmount) {
        return itemAmount * gradeDiscountRate(grade) / 100;
    }
}
