package com.example.shop.order;

import com.example.shop.common.ApiResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@RequestMapping("/orders")
public class OrderController {
    private final OrderService orderService;
    private final CancelService cancelService;

    public OrderController(OrderService orderService, CancelService cancelService) {
        this.orderService = orderService;
        this.cancelService = cancelService;
    }

    @GetMapping
    public String list(@ModelAttribute("search") OrderSearchDto search, Model model) {
        model.addAttribute("orders", orderService.search(search));
        model.addAttribute("total", orderService.count(search));
        return "order/list";
    }

    @GetMapping("/{orderId}")
    public String detail(@PathVariable Long orderId, Model model) {
        Order order = orderService.get(orderId);
        model.addAttribute("order", order);
        model.addAttribute("cancelable", cancelService.isCancelable(order));
        return "order/detail";
    }

    @GetMapping("/new")
    public String form(Model model) {
        model.addAttribute("request", new OrderRequest());
        return "order/form";
    }

    @PostMapping
    @ResponseBody
    public ApiResponse<Long> place(@RequestBody OrderRequest request) {
        return ApiResponse.ok(orderService.placeOrder(request));
    }

    @GetMapping("/{orderId}/cancel")
    public String cancelForm(@PathVariable Long orderId, Model model) {
        model.addAttribute("order", orderService.get(orderId));
        return "order/cancel";
    }

    @PostMapping("/{orderId}/cancel")
    public String cancel(@PathVariable Long orderId) {
        cancelService.cancel(orderId);
        return "redirect:/orders/" + orderId;
    }
}
