package com.example.shop.order.controller;

import com.example.shop.common.response.ApiResponse;
import com.example.shop.common.response.PageResponse;
import com.example.shop.order.dto.OrderCreateRequest;
import com.example.shop.order.dto.OrderFromCartRequest;
import com.example.shop.order.dto.OrderResponse;
import com.example.shop.order.dto.OrderSummaryResponse;
import com.example.shop.order.service.OrderQueryService;
import com.example.shop.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
    private final OrderQueryService orderQueryService;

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

    // 주문 목록 (최신순)
    @GetMapping
    public ApiResponse<PageResponse<OrderSummaryResponse>> list(
            @RequestHeader("X-Member-Id") Long memberId,
            @PageableDefault(size = 20, sort = "orderedAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        return ApiResponse.ok(orderQueryService.getOrders(memberId, pageable));
    }

    // 주문 상세 (주문번호로 조회)
    @GetMapping("/{orderNumber}")
    public ApiResponse<OrderResponse> get(@RequestHeader("X-Member-Id") Long memberId,
                                          @PathVariable String orderNumber) {
        return ApiResponse.ok(orderQueryService.getOrder(memberId, orderNumber));
    }
}