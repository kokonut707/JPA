package com.example.shop.payment.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.order.domain.Order;
import com.example.shop.order.domain.OrderStatus;
import com.example.shop.order.repository.OrderRepository;
import com.example.shop.payment.domain.Payment;
import com.example.shop.payment.domain.PaymentStatus;
import com.example.shop.payment.dto.PaymentResponse;
import com.example.shop.payment.pg.PgClient;
import com.example.shop.payment.pg.PgResponse;
import com.example.shop.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentService {

    // payment.idempotency_key 컬럼 길이와 같다
    private static final int KEY_MAX_LENGTH = 64;

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final PgClient pgClient;

    @Transactional
    public PaymentResponse pay(Long memberId, String orderNumber, String idempotencyKey) {
        validateKey(idempotencyKey);

        // 본인의 주문만 조회하고(남의 주문은 404), 주문 행을 잠가서 읽는다.
        // 같은 주문에 대한 동시 결제 요청은 여기서 한 줄로 서므로, 먼저 온 요청이 끝난 뒤에
        // 뒤의 요청이 아래 조회를 하게 된다. 이 잠금 조회가 트랜잭션의 첫 쿼리여야 한다
        // (MySQL REPEATABLE READ에서는 첫 일반 조회 시점의 스냅샷을 쓰기 때문)
        Order order = orderRepository.findForUpdate(orderNumber, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        // 같은 키로 이미 처리한 결제가 있으면 PG를 다시 호출하지 않고 저장된 결과를 돌려준다
        Optional<Payment> sameKey = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (sameKey.isPresent()) {
            Payment saved = sameKey.get();
            if (!saved.getOrderId().equals(order.getId())) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            return PaymentResponse.of(saved, order);
        }

        // 새 키로는 결제 대기 상태의 주문만 결제할 수 있다
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BusinessException(ErrorCode.INVALID_ORDER_STATE);
        }

        // 이 주문의 결제가 이미 있으면 실패한 결제만 다시 시도할 수 있다 (같은 결제 행을 재사용)
        Optional<Payment> existing = paymentRepository.findByOrderId(order.getId());
        if (existing.isPresent() && existing.get().getStatus() != PaymentStatus.FAILED) {
            throw new BusinessException(ErrorCode.DUPLICATE_PAYMENT);
        }

        // 금액은 요청이 아니라 주문 합계를 쓴다
        long amount = order.getTotalAmount();
        PgResponse pg = pgClient.approve(order.getOrderNumber(), amount);

        Payment payment = applyResult(existing, order, idempotencyKey, amount, pg);
        save(payment);
        if (pg.success()) {
            order.markPaid();
        }
        return PaymentResponse.of(payment, order);
    }

    private Payment applyResult(Optional<Payment> existing, Order order, String idempotencyKey,
                                long amount, PgResponse pg) {
        if (existing.isEmpty()) {
            return pg.success()
                    ? Payment.approved(order.getId(), idempotencyKey, amount, pg.pgTxId())
                    : Payment.failed(order.getId(), idempotencyKey, amount);
        }
        Payment payment = existing.get();
        if (pg.success()) {
            payment.markApproved(idempotencyKey, pg.pgTxId());
        } else {
            payment.markFailed(idempotencyKey);
        }
        return payment;
    }

    // 바로 flush해서 키 UNIQUE 충돌을 여기서 잡는다. 서로 다른 주문에 같은 키가 동시에 들어온 경우의
    // 최후 방어선이다 (주문 락은 주문마다 따로라 서로 막지 못한다)
    private void save(Payment payment) {
        try {
            paymentRepository.saveAndFlush(payment);
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
    }

    private void validateKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.length() > KEY_MAX_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }
}
