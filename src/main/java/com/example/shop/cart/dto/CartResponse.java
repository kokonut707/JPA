package com.example.shop.cart.dto;

import java.util.List;

// totalAmount는 주문 가능한(판매중) 항목만 합산한다
public record CartResponse(List<CartItemResponse> items, long totalAmount) {
}