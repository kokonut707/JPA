package com.example.shop.order.domain;

public enum DeliveryStatus {
    READY,      // 배송 준비
    SHIPPING,   // 배송 중
    DELIVERED;  // 배송 완료

    public boolean canTransitionTo(DeliveryStatus next) {
        return switch (this) {
            case READY -> next == SHIPPING;
            case SHIPPING -> next == DELIVERED;
            case DELIVERED -> false;   // 종료 상태
        };
    }
}
