package com.example.shop.payment.domain;

import com.example.shop.common.entity.BaseTimeEntity;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 주문과 1:1. 연관관계 대신 ID만 보관한다
    @Column(nullable = false, unique = true)
    private Long orderId;

    // 마지막으로 처리한 요청의 멱등성 키. 실패 후 새 키로 재시도하면 변경된다
    @Column(nullable = false, unique = true, length = 64)
    private String idempotencyKey;

    // 결제 금액은 주문 합계에서 가져와 저장한다 (요청 값을 쓰지 않는다)
    @Column(nullable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    // PG에서 받은 거래 ID (무조건 성공된 값)
    @Column(length = 100)
    private String pgTxId;

    public static Payment approved(Long orderId, String idempotencyKey, long amount,
                                   String pgTxId) {
        Payment payment = create(orderId, idempotencyKey, amount);
        payment.status = PaymentStatus.APPROVED;
        payment.pgTxId = pgTxId;
        return payment;
    }

    public static Payment failed(Long orderId, String idempotencyKey, long amount) {
        Payment payment = create(orderId, idempotencyKey, amount);
        payment.status = PaymentStatus.FAILED;
        return payment;
    }

    private static Payment create(Long orderId, String idempotencyKey, long amount) {
        if (orderId == null || isBlank(idempotencyKey) || amount < 1) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        Payment payment = new Payment();
        payment.orderId = orderId;
        payment.idempotencyKey = idempotencyKey;
        payment.amount = amount;
        return payment;
    }

    // 실패한 결제를 새 키로 다시 시도해 승인된 경우
    public void markApproved(String idempotencyKey, String pgTxId) {
        requireKey(idempotencyKey);
        changeStatus(PaymentStatus.APPROVED);
        this.idempotencyKey = idempotencyKey;
        this.pgTxId = pgTxId;
    }

    // 실패한 결제를 새 키로 다시 시도했는데 실패한 경우
    public void markFailed(String idempotencyKey) {
        requireKey(idempotencyKey);
        changeStatus(PaymentStatus.FAILED);
        this.idempotencyKey = idempotencyKey;
        this.pgTxId = null;
    }

    public void refund() {
        changeStatus(PaymentStatus.REFUNDED);
    }

    // 허용되지 않은 변경은 예외로 처리
    private void changeStatus(PaymentStatus next) {
        if (!this.status.canTransitionTo(next)) {
            throw new BusinessException(ErrorCode.INVALID_PAYMENT_STATE);
        }
        this.status = next;
    }

    private static void requireKey(String idempotencyKey) {
        if (isBlank(idempotencyKey)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
