package com.example.shop.member;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MemberMapper {
    List<Member> selectMembers(MemberSearchDto search);

    int countMembers(MemberSearchDto search);

    Member selectMember(@Param("memberId") Long memberId);

    int insertMember(Member member);

    int updateMember(Member member);

    int updateGrade(@Param("memberId") Long memberId, @Param("grade") String grade);

    List<Member> selectAllActive();
}
