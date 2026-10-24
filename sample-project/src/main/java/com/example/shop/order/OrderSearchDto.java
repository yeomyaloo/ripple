package com.example.shop.order;

import com.example.shop.common.PageRequest;

public class OrderSearchDto extends PageRequest {
    private Long memberId;
    private String status;
    private String fromDate;
    private String toDate;

    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getFromDate() { return fromDate; }
    public void setFromDate(String fromDate) { this.fromDate = fromDate; }
    public String getToDate() { return toDate; }
    public void setToDate(String toDate) { this.toDate = toDate; }
}
