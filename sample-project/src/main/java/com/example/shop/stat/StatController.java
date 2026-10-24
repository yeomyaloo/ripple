package com.example.shop.stat;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/stats")
public class StatController {
    private final StatService statService;

    public StatController(StatService statService) {
        this.statService = statService;
    }

    @GetMapping
    public String dashboard(Model model) {
        model.addAttribute("gradeStats", statService.gradeStats());
        model.addAttribute("dailySales", statService.dailySales());
        return "stat/dashboard";
    }
}
