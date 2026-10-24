package com.example.shop.member;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/members")
public class MemberController {
    private final MemberService memberService;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping
    public String list(@ModelAttribute("search") MemberSearchDto search, Model model) {
        model.addAttribute("members", memberService.search(search));
        model.addAttribute("total", memberService.count(search));
        return "member/list";
    }

    @GetMapping("/{memberId}")
    public String detail(@PathVariable Long memberId, Model model) {
        model.addAttribute("member", memberService.get(memberId));
        model.addAttribute("remaining", memberService.remainingToNextGrade(memberId));
        return "member/detail";
    }

    @GetMapping("/new")
    public String form(Model model) {
        model.addAttribute("member", new Member());
        return "member/form";
    }

    @PostMapping
    public String save(@ModelAttribute Member member) {
        if (member.getMemberId() == null) {
            memberService.register(member);
        } else {
            memberService.update(member);
        }
        return "redirect:/members";
    }
}
