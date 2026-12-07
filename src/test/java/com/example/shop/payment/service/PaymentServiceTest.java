package com.example.shop.payment.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.order.domain.Order;
import com.example.shop.order.domain.OrderItem;
import com.example.shop.order.repository.OrderRepository;
import com.example.shop.payment.domain.Payment;
import com.example.shop.payment.domain.PaymentStatus;
import com.example.shop.payment.dto.PaymentResponse;
import com.example.shop.payment.pg.PgClient;
import com.example.shop.payment.pg.PgResponse;
import com.example.shop.payment.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    private static final String ORDER_NUMBER = "202612070000001";
    private static final long ORDER_ID = 10L;
    private static final long AMOUNT = 150000;

    @Mock
    OrderRepository orderRepository;

    @Mock
    PaymentRepository paymentRepository;

    @Mock
    PgClient pgClient;

    @InjectMocks
    PaymentService paymentService;

    private Member member() {
        return Member.create("a@example.com", "encoded", "Tester", "010-1234-5678",
                new Address("06236", "Seoul", "101"));
    }

    // 키보드 3개(합계 150000원)를 주문한 PENDING 상태의 주문
    private Order order() {
        Order order = Order.create(ORDER_NUMBER, member(),
                List.of(OrderItem.create(1L, "Keyboard", 50000, 3)), LocalDateTime.now());
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
        return order;
    }

    private void stubOrder(Order order) {
        given(orderRepository.findForUpdate(ORDER_NUMBER, 1L)).willReturn(Optional.of(order));
    }

    private void stubSave() {
        given(paymentRepository.saveAndFlush(any(Payment.class))).willAnswer(i -> i.getArgument(0));
    }

    private static void assertErrorCode(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expected);
    }

    @Test
    void pay_firstRequest_approvesAndMarksOrderPaid() {
        Order order = order();
        stubOrder(order);
        given(paymentRepository.findByIdempotencyKey("key-1")).willReturn(Optional.empty());
        given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.empty());
        given(pgClient.approve(ORDER_NUMBER, AMOUNT)).willReturn(PgResponse.success("TX-1"));
        stubSave();

        PaymentResponse response = paymentService.pay(1L, ORDER_NUMBER, "key-1");

        assertThat(response.status()).isEqualTo("APPROVED");
        assertThat(response.amount()).isEqualTo(AMOUNT);
        assertThat(response.pgTxId()).isEqualTo("TX-1");
        assertThat(response.orderStatus()).isEqualTo("PAID");
        verify(pgClient, times(1)).approve(ORDER_NUMBER, AMOUNT);
    }

    @Test
    void pay_pgFailure_savesFailedPaymentAndKeepsOrderPending() {
        Order order = order();
        stubOrder(order);
        given(paymentRepository.findByIdempotencyKey("key-1")).willReturn(Optional.empty());
        given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.empty());
        given(pgClient.approve(ORDER_NUMBER, AMOUNT)).willReturn(PgResponse.failure());
        stubSave();

        PaymentResponse response = paymentService.pay(1L, ORDER_NUMBER, "key-1");

        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(response.orderStatus()).isEqualTo("PENDING");
        verify(paymentRepository).saveAndFlush(any(Payment.class));
    }

    @Test
    void pay_sameKeySameOrder_replaysSavedResultWithoutCallingPg() {
        Order order = order();
        order.markPaid();
        Payment saved = Payment.approved(ORDER_ID, "key-1", AMOUNT, "TX-1");
        stubOrder(order);
        given(paymentRepository.findByIdempotencyKey("key-1")).willReturn(Optional.of(saved));

        PaymentResponse response = paymentService.pay(1L, ORDER_NUMBER, "key-1");

        assertThat(response.status()).isEqualTo("APPROVED");
        assertThat(response.pgTxId()).isEqualTo("TX-1");
        verify(pgClient, never()).approve(anyString(), anyLong());
        verify(paymentRepository, never()).saveAndFlush(any());
    }

    @Test
    void pay_sameKeyOnFailedPayment_replaysTheFailureWithoutRetrying() {
        Order order = order();
        Payment failed = Payment.failed(ORDER_ID, "key-1", AMOUNT);
        stubOrder(order);
        given(paymentRepository.findByIdempotencyKey("key-1")).willReturn(Optional.of(failed));

        PaymentResponse response = paymentService.pay(1L, ORDER_NUMBER, "key-1");

        assertThat(response.status()).isEqualTo("FAILED");
        verify(pgClient, never()).approve(anyString(), anyLong());
    }

    @Test
    void pay_sameKeyOnAnotherOrder_throwsConflict() {
        stubOrder(order());
        Payment other = Payment.approved(99L, "key-1", AMOUNT, "TX-9");
        given(paymentRepository.findByIdempotencyKey("key-1")).willReturn(Optional.of(other));

        assertErrorCode(() -> paymentService.pay(1L, ORDER_NUMBER, "key-1"),
                ErrorCode.IDEMPOTENCY_KEY_REUSED);
        verify(pgClient, never()).approve(anyString(), anyLong());
    }

    @Test
    void pay_newKeyOnPaidOrder_throwsInvalidOrderState() {
        Order order = order();
        order.markPaid();
        stubOrder(order);
        given(paymentRepository.findByIdempotencyKey("key-2")).willReturn(Optional.empty());

        assertErrorCode(() -> paymentService.pay(1L, ORDER_NUMBER, "key-2"),
                ErrorCode.INVALID_ORDER_STATE);
        verify(pgClient, never()).approve(anyString(), anyLong());
    }

    @Test
    void pay_retryAfterFailure_reusesPaymentRowWithNewKey() {
        Order order = order();
        Payment failed = Payment.failed(ORDER_ID, "key-1", AMOUNT);
        stubOrder(order);
        given(paymentRepository.findByIdempotencyKey("key-2")).willReturn(Optional.empty());
        given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.of(failed));
        given(pgClient.approve(ORDER_NUMBER, AMOUNT)).willReturn(PgResponse.success("TX-2"));
        stubSave();

        PaymentResponse response = paymentService.pay(1L, ORDER_NUMBER, "key-2");

        assertThat(response.status()).isEqualTo("APPROVED");
        assertThat(response.orderStatus()).isEqualTo("PAID");
        assertThat(failed.getIdempotencyKey()).isEqualTo("key-2");
        assertThat(failed.getPgTxId()).isEqualTo("TX-2");
    }

    @Test
    void pay_retryAfterFailure_failsAgain_staysFailedWithNewKey() {
        Order order = order();
        Payment failed = Payment.failed(ORDER_ID, "key-1", AMOUNT);
        stubOrder(order);
        given(paymentRepository.findByIdempotencyKey("key-2")).willReturn(Optional.empty());
        given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.of(failed));
        given(pgClient.approve(ORDER_NUMBER, AMOUNT)).willReturn(PgResponse.failure());
        stubSave();

        PaymentResponse response = paymentService.pay(1L, ORDER_NUMBER, "key-2");

        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(response.orderStatus()).isEqualTo("PENDING");
        assertThat(failed.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(failed.getIdempotencyKey()).isEqualTo("key-2");
    }

    @Test
    void pay_existingApprovedPaymentOnPendingOrder_throwsDuplicatePayment() {
        // 정상 흐름에서는 생기지 않는 불일치 데이터. 다시 승인하지 않고 막는다
        stubOrder(order());
        given(paymentRepository.findByIdempotencyKey("key-2")).willReturn(Optional.empty());
        given(paymentRepository.findByOrderId(ORDER_ID))
                .willReturn(Optional.of(Payment.approved(ORDER_ID, "key-1", AMOUNT, "TX-1")));

        assertErrorCode(() -> paymentService.pay(1L, ORDER_NUMBER, "key-2"),
                ErrorCode.DUPLICATE_PAYMENT);
        verify(pgClient, never()).approve(anyString(), anyLong());
    }

    @Test
    void pay_otherMembersOrder_throwsNotFound() {
        // 소유자 조건을 쿼리에 넣었기 때문에 남의 주문은 "없는 주문"과 같은 결과가 된다
        given(orderRepository.findForUpdate(ORDER_NUMBER, 2L)).willReturn(Optional.empty());

        assertErrorCode(() -> paymentService.pay(2L, ORDER_NUMBER, "key-1"),
                ErrorCode.ORDER_NOT_FOUND);
        verify(pgClient, never()).approve(anyString(), anyLong());
    }

    @Test
    void pay_invalidKey_throwsBeforeAnyLookup() {
        assertErrorCode(() -> paymentService.pay(1L, ORDER_NUMBER, " "), ErrorCode.INVALID_INPUT);
        assertErrorCode(() -> paymentService.pay(1L, ORDER_NUMBER, "k".repeat(65)),
                ErrorCode.INVALID_INPUT);
        verifyNoInteractions(orderRepository, paymentRepository, pgClient);
    }

    @Test
    void pay_keyUniqueViolationOnSave_throwsConflict() {
        stubOrder(order());
        given(paymentRepository.findByIdempotencyKey("key-1")).willReturn(Optional.empty());
        given(paymentRepository.findByOrderId(ORDER_ID)).willReturn(Optional.empty());
        given(pgClient.approve(ORDER_NUMBER, AMOUNT)).willReturn(PgResponse.success("TX-1"));
        given(paymentRepository.saveAndFlush(any(Payment.class)))
                .willThrow(new DataIntegrityViolationException("duplicate key"));

        assertErrorCode(() -> paymentService.pay(1L, ORDER_NUMBER, "key-1"),
                ErrorCode.IDEMPOTENCY_KEY_REUSED);
    }
}
