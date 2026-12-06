package com.example.shop.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

// delivery가 null이면 회원 프로필의 이름/전화번호/주소를 배송지로 쓴다
public record OrderCreateRequest(
        @NotEmpty @Valid List<OrderLineRequest> items,
        @Valid DeliveryRequest delivery) {
}