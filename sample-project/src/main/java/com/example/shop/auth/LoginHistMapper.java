package com.example.shop.auth;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface LoginHistMapper {
    int insertHistory(LoginHistory history);

    int countRecentFailures(@Param("loginId") String loginId, @Param("minutes") int minutes);

    int deleteOlderThan(@Param("days") int days);
}
