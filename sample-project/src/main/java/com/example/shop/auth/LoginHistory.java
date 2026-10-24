package com.example.shop.auth;

import java.time.LocalDateTime;

public class LoginHistory {
    private Long loginHistId;
    private String loginId;
    private boolean success;
    private String ip;
    private LocalDateTime loginAt;

    public Long getLoginHistId() { return loginHistId; }
    public void setLoginHistId(Long loginHistId) { this.loginHistId = loginHistId; }
    public String getLoginId() { return loginId; }
    public void setLoginId(String loginId) { this.loginId = loginId; }
    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
    public LocalDateTime getLoginAt() { return loginAt; }
    public void setLoginAt(LocalDateTime loginAt) { this.loginAt = loginAt; }
}
