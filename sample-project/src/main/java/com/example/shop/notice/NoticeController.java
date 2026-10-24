package com.example.shop.notice;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/notices")
public class NoticeController {
    private final NoticeService noticeService;

    public NoticeController(NoticeService noticeService) {
        this.noticeService = noticeService;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("notices", noticeService.list());
        return "notice/list";
    }

    @GetMapping("/{noticeId}")
    public String detail(@PathVariable Long noticeId, Model model) {
        model.addAttribute("notice", noticeService.read(noticeId));
        return "notice/detail";
    }

    @GetMapping("/new")
    public String form(Model model) {
        model.addAttribute("notice", new Notice());
        return "notice/form";
    }

    @PostMapping
    public String save(@ModelAttribute Notice notice) {
        noticeService.write(notice);
        return "redirect:/notices";
    }
}
