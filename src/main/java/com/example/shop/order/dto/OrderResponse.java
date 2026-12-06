package com.example.shop.order.dto;

import com.example.shop.order.domain.Delivery;
import com.example.shop.order.domain.Order;

import java.time.LocalDateTime;
import java.util.List;

public record OrderResponse(Long orderId, String orderNumber, String status, long totalAmount,
                            LocalDateTime orderedAt, List<OrderItemResponse> items,
                            DeliveryResponse delivery) {

    public static OrderResponse of(Order order, Delivery delivery) {
        return new OrderResponse(order.getId(), order.getOrderNumber(), order.getStatus().name(),
                order.getTotalAmount(), order.getOrderedAt(),
                order.getItems().stream().map(OrderItemResponse::from).toList(),
                DeliveryResponse.from(delivery));
    }
}