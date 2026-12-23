package com.obs.gateway.api;

import com.obs.gateway.service.OrderService;
import com.obs.gateway.service.OrderService.CheckoutResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/checkout")
public class CheckoutController {

    private final OrderService orderService;

    public CheckoutController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public CheckoutResult checkout(@RequestBody(required = false) CheckoutRequest request) {
        String sku = request == null ? null : request.sku();
        Integer quantity = request == null ? null : request.quantity();
        int qty = quantity == null ? 1 : quantity;
        if (qty < 1) {
            throw new IllegalArgumentException("quantity must be >= 1");
        }
        return orderService.checkout(sku, qty);
    }

    public record CheckoutRequest(String sku, Integer quantity) {
    }
}
