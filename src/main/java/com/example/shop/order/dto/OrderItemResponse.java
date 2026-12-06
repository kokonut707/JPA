package com.example.shop.order.dto;

import com.example.shop.order.domain.OrderItem;

public record OrderItemResponse(Long productId, String productName,
                                long unitPrice, int quantity, long lineAmount) {

    public static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(item.getProductId(), item.getProductName(),
                item.getUnitPrice(), item.getQuantity(), item.getLineAmount());
    }
}