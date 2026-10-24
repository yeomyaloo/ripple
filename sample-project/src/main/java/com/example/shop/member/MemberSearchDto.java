package com.example.shop.member;

import com.example.shop.common.PageRequest;

public class MemberSearchDto extends PageRequest {
    private String keyword;
    private String grade;
    private String status;

    public String getKeyword() { return keyword; }
    public void setKeyword(String keyword) { this.keyword = keyword; }
    public String getGrade() { return grade; }
    public void setGrade(String grade) { this.grade = grade; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
