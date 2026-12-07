package com.example.shop.payment.dto;

import com.example.shop.order.domain.Order;
import com.example.shop.payment.domain.Payment;

// 결제가 실패해도(status=FAILED) 요청 자체는 정상 처리된 것이라 200으로 응답하고, 결과는 status로 알린다
public record PaymentResponse(
        Long paymentId,
        String orderNumber,
        String status,
        long amount,
        String pgTxId,
        String orderStatus
) {

    public static PaymentResponse of(Payment payment, Order order) {
        return new PaymentResponse(payment.getId(), order.getOrderNumber(),
                payment.getStatus().name(), payment.getAmount(), payment.getPgTxId(),
                order.getStatus().name());
    }
}
