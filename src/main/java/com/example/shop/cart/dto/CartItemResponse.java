package com.example.shop.cart.dto;

public record CartItemResponse(Long cartItemId, Long productId, String productName,
                               long unitPrice, int quantity, long lineAmount,
                               boolean orderable) {
}