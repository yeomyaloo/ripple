package com.example.shop.admin;

import com.example.shop.auth.LoginService;
import com.example.shop.code.CommonCodeService;
import com.example.shop.common.ApiResponse;
import com.example.shop.member.GradeService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin")
public class AdminController {
    private final GradeService gradeService;
    private final LoginService loginService;
    private final CommonCodeService commonCodeService;

    public AdminController(GradeService gradeService, LoginService loginService, CommonCodeService commonCodeService) {
        this.gradeService = gradeService;
        this.loginService = loginService;
        this.commonCodeService = commonCodeService;
    }

    @PostMapping("/grades/recalculate")
    public ApiResponse<Integer> recalculateGrades() {
        return ApiResponse.ok(gradeService.recalculateAll());
    }

    @PostMapping("/login-history/purge")
    public ApiResponse<Integer> purgeLoginHistory() {
        return ApiResponse.ok(loginService.purgeOldHistory());
    }

    @PostMapping("/codes/evict")
    public ApiResponse<Void> evictCodes() {
        commonCodeService.evict();
        return ApiResponse.ok(null);
    }
}
