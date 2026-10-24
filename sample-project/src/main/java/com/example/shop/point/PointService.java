package com.example.shop.point;

import com.example.shop.member.Member;
import com.example.shop.member.MemberGrade;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PointService {
    private final PointMapper pointMapper;

    public PointService(PointMapper pointMapper) {
        this.pointMapper = pointMapper;
    }

    /** 등급별 적립률(%). */
    public int earnRate(MemberGrade grade) {
        switch (grade) {
            case BRONZE:
                return 1;
            case SILVER:
                return 2;
            case GOLD:
                return 3;
            default:
                return 0;
        }
    }

    public void earn(Member member, Long orderId, long payAmount) {
        int amount = (int) (payAmount * earnRate(member.getGrade()) / 100);
        PointHistory history = new PointHistory();
        history.setMemberId(member.getMemberId());
        history.setOrderId(orderId);
        history.setAmount(amount);
        history.setReason("ORDER_EARN");
        pointMapper.insertHistory(history);
        pointMapper.addBalance(member.getMemberId(), amount);
    }

    public void revoke(Long memberId, Long orderId) {
        List<PointHistory> list = pointMapper.selectByOrder(memberId, orderId);
        for (PointHistory h : list) {
            PointHistory back = new PointHistory();
            back.setMemberId(memberId);
            back.setOrderId(orderId);
            back.setAmount(-h.getAmount());
            back.setReason("ORDER_CANCEL");
            pointMapper.insertHistory(back);
            pointMapper.addBalance(memberId, -h.getAmount());
        }
    }
}
