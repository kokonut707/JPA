package com.example.shop.order.dto;

import com.example.shop.order.domain.Order;
import com.example.shop.order.domain.OrderItem;

import java.time.LocalDateTime;
import java.util.List;

// 목록 화면용 요약 (화면에서 firstItemName과 itemCount로 "Keyboard 외 2건"와 같이 표시하기 위함)
public record OrderSummaryResponse(String orderNumber, String status, long totalAmount,
                                   LocalDateTime orderedAt, int itemCount, String firstItemName) {

    public static OrderSummaryResponse from(Order order) {
        // order.getItems()는 지연 로딩이지만 @BatchSize로 페이지의 주문 항목을 쿼리 한 번으로 읽는다
        List<OrderItem> items = order.getItems();
        String firstItemName = items.isEmpty() ? null : items.get(0).getProductName();
        return new OrderSummaryResponse(order.getOrderNumber(), order.getStatus().name(),
                order.getTotalAmount(), order.getOrderedAt(), items.size(), firstItemName);
    }
}