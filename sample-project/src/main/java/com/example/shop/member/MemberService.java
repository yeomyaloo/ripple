package com.example.shop.member;

import com.example.shop.common.BusinessException;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class MemberService {
    private final MemberMapper memberMapper;
    private final GradeService gradeService;

    public MemberService(MemberMapper memberMapper, GradeService gradeService) {
        this.memberMapper = memberMapper;
        this.gradeService = gradeService;
    }

    public List<Member> search(MemberSearchDto search) {
        return memberMapper.selectMembers(search);
    }

    public int count(MemberSearchDto search) {
        return memberMapper.countMembers(search);
    }

    public Member get(Long memberId) {
        Member member = memberMapper.selectMember(memberId);
        if (member == null) {
            throw new BusinessException("MEMBER_NOT_FOUND", "회원을 찾을 수 없습니다.");
        }
        return member;
    }

    public void register(Member member) {
        member.setGrade(MemberGrade.BRONZE);
        member.setStatus(MemberStatus.ACTIVE);
        memberMapper.insertMember(member);
    }

    public void update(Member member) {
        memberMapper.updateMember(member);
    }

    public long remainingToNextGrade(Long memberId) {
        return gradeService.remainingToNextGrade(get(memberId));
    }
}
