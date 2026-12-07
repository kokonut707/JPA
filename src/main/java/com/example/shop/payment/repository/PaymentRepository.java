package com.example.shop.payment.repository;

import com.example.shop.payment.domain.Payment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    // 주문당 결제 한번 발생한다 (order_id UNIQUE)
    Optional<Payment> findByOrderId(Long orderId);

    // 같은 멱등성 키로 이미 처리한 결제가 있는지 확인한다
    Optional<Payment> findByIdempotencyKey(String idempotencyKey);
}
