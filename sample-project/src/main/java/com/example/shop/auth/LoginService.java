package com.example.shop.auth;

import com.example.shop.common.BusinessException;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;

@Service
public class LoginService {
    /** 연속 실패 허용 횟수. */
    public static final int MAX_FAIL_COUNT = 5;
    /** 로그인 이력 보관 기간(일). */
    public static final int LOGIN_HIST_RETENTION_DAYS = 90;

    private final LoginHistMapper loginHistMapper;

    public LoginService(LoginHistMapper loginHistMapper) {
        this.loginHistMapper = loginHistMapper;
    }

    public void login(String loginId, String password, String ip) {
        if (loginHistMapper.countRecentFailures(loginId, 30) >= MAX_FAIL_COUNT) {
            throw new BusinessException("LOGIN_LOCKED", "로그인 5회 실패로 30분간 잠겼습니다.");
        }
        boolean ok = password != null && password.length() >= 8;
        LoginHistory history = new LoginHistory();
        history.setLoginId(loginId);
        history.setSuccess(ok);
        history.setIp(ip);
        history.setLoginAt(LocalDateTime.now());
        loginHistMapper.insertHistory(history);
        if (!ok) {
            throw new BusinessException("LOGIN_FAILED", "아이디 또는 비밀번호가 올바르지 않습니다.");
        }
    }

    public int purgeOldHistory() {
        return loginHistMapper.deleteOlderThan(LOGIN_HIST_RETENTION_DAYS);
    }
}
