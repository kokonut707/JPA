package com.example.shop.payment.domain;

public enum PaymentStatus {
    APPROVED,   // 승인됨
    FAILED,     // 승인 실패 (같은 결제 행으로 재시도할 수 있음)
    REFUNDED;   // 환불됨

    // FAILED -> FAILED는 재시도해서 다시 실패한 경우
    public boolean canTransitionTo(PaymentStatus next) {
        return switch (this) {
            case FAILED -> next == APPROVED || next == FAILED;
            case APPROVED -> next == REFUNDED;
            case REFUNDED -> false;   // 종료 상태
        };
    }
}
