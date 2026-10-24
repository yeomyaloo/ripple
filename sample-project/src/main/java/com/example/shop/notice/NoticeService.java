package com.example.shop.notice;

import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class NoticeService {
    private final NoticeMapper noticeMapper;

    public NoticeService(NoticeMapper noticeMapper) {
        this.noticeMapper = noticeMapper;
    }

    public List<Notice> list() {
        return noticeMapper.selectNotices();
    }

    public Notice read(Long noticeId) {
        noticeMapper.increaseViewCount(noticeId);
        return noticeMapper.selectNotice(noticeId);
    }

    public void write(Notice notice) {
        noticeMapper.insertNotice(notice);
    }
}
