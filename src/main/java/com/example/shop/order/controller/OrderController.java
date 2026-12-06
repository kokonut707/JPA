package com.example.shop.order.controller;

import com.example.shop.common.response.ApiResponse;
import com.example.shop.order.dto.OrderCreateRequest;
import com.example.shop.order.dto.OrderFromCartRequest;
import com.example.shop.order.dto.OrderResponse;
import com.example.shop.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    // TODO: X-Member-Id 헤더는 6일차에 JWT 인증 정보로 교체 예정
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<OrderResponse> create(@RequestHeader("X-Member-Id") Long memberId,
                                             @Valid @RequestBody OrderCreateRequest request) {
        return ApiResponse.ok(orderService.createOrder(memberId, request));
    }

    // 요청 값이 없으면 회원 프로필의 배송지를 쓴다
    @PostMapping("/from-cart")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<OrderResponse> createFromCart(
            @RequestHeader("X-Member-Id") Long memberId,
            @Valid @RequestBody(required = false) OrderFromCartRequest request) {
        return ApiResponse.ok(orderService.createOrderFromCart(memberId, request));
    }
}