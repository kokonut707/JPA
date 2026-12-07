package com.example.shop.order.controller;

import com.example.shop.common.response.ApiResponse;
import com.example.shop.order.dto.OrderResponse;
import com.example.shop.order.service.OrderFulfillmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 관리자 전용 API. TODO: 인증이 없는 상태이므로 6일차에 /api/admin/** 에 ADMIN 권한을 건다
@RestController
@RequestMapping("/api/admin/orders")
@RequiredArgsConstructor
public class OrderFulfillmentController {

    private final OrderFulfillmentService fulfillmentService;

    // 출고: 결제 완료 주문 -> 배송 중
    @PostMapping("/{orderNumber}/ship")
    public ApiResponse<OrderResponse> ship(@PathVariable String orderNumber) {
        return ApiResponse.ok(fulfillmentService.ship(orderNumber));
    }

    // 배송 완료: 배송 중 주문 -> 배송 완료
    @PostMapping("/{orderNumber}/deliver")
    public ApiResponse<OrderResponse> deliver(@PathVariable String orderNumber) {
        return ApiResponse.ok(fulfillmentService.deliver(orderNumber));
    }
}
