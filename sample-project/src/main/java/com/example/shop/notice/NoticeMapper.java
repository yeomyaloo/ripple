package com.example.shop.notice;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NoticeMapper {
    List<Notice> selectNotices();

    Notice selectNotice(@Param("noticeId") Long noticeId);

    int insertNotice(Notice notice);

    int increaseViewCount(@Param("noticeId") Long noticeId);
}
