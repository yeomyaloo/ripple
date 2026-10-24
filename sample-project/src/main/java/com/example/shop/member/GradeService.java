package com.example.shop.member;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GradeService {
    public static final long SILVER_THRESHOLD = 300_000L;
    public static final long GOLD_THRESHOLD = 1_000_000L;

    private final MemberMapper memberMapper;

    public GradeService(MemberMapper memberMapper) {
        this.memberMapper = memberMapper;
    }

    /** 누적 주문금액으로 등급을 산정한다. */
    public MemberGrade calculateGrade(long totalOrderAmount) {
        if (totalOrderAmount >= GOLD_THRESHOLD) {
            return MemberGrade.GOLD;
        }
        if (totalOrderAmount >= SILVER_THRESHOLD) {
            return MemberGrade.SILVER;
        }
        return MemberGrade.BRONZE;
    }

    /** 다음 등급까지 남은 금액. */
    public long remainingToNextGrade(Member member) {
        switch (member.getGrade()) {
            case BRONZE:
                return SILVER_THRESHOLD - member.getTotalOrderAmount();
            case SILVER:
                return GOLD_THRESHOLD - member.getTotalOrderAmount();
            case GOLD:
                return 0L;
            default:
                throw new IllegalStateException("알 수 없는 등급: " + member.getGrade());
        }
    }

    /** 월 1회 배치: 전체 회원 등급 재산정. */
    @Transactional
    public int recalculateAll() {
        List<Member> members = memberMapper.selectAllActive();
        int changed = 0;
        for (Member m : members) {
            MemberGrade next = calculateGrade(m.getTotalOrderAmount());
            if (next != m.getGrade()) {
                memberMapper.updateGrade(m.getMemberId(), next.name());
                changed++;
            }
        }
        return changed;
    }
}
