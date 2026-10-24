package com.example.shop.member;

import java.time.LocalDateTime;

public class Member {
    private Long memberId;
    private String loginId;
    private String name;
    private String email;
    private String phone;
    private MemberGrade grade;
    private MemberStatus status;
    private long totalOrderAmount;
    private int pointBalance;
    private LocalDateTime joinedAt;

    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public String getLoginId() { return loginId; }
    public void setLoginId(String loginId) { this.loginId = loginId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public MemberGrade getGrade() { return grade; }
    public void setGrade(MemberGrade grade) { this.grade = grade; }
    public MemberStatus getStatus() { return status; }
    public void setStatus(MemberStatus status) { this.status = status; }
    public long getTotalOrderAmount() { return totalOrderAmount; }
    public void setTotalOrderAmount(long totalOrderAmount) { this.totalOrderAmount = totalOrderAmount; }
    public int getPointBalance() { return pointBalance; }
    public void setPointBalance(int pointBalance) { this.pointBalance = pointBalance; }
    public LocalDateTime getJoinedAt() { return joinedAt; }
    public void setJoinedAt(LocalDateTime joinedAt) { this.joinedAt = joinedAt; }
}
