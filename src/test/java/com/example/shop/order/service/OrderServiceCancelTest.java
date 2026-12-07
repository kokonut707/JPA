package com.example.shop.order.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.order.domain.Delivery;
import com.example.shop.order.domain.Order;
import com.example.shop.order.domain.OrderItem;
import com.example.shop.order.dto.OrderResponse;
import com.example.shop.order.repository.DeliveryRepository;
import com.example.shop.order.repository.OrderRepository;
import com.example.shop.payment.domain.Payment;
import com.example.shop.payment.domain.PaymentStatus;
import com.example.shop.payment.pg.PgClient;
import com.example.shop.payment.pg.PgResponse;
import com.example.shop.payment.repository.PaymentRepository;
import com.example.shop.product.repository.StockRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OrderServiceCancelTest {

    private static final String ORDER_NUMBER = "202612060000001";
    private static final long AMOUNT = 130000;   // 키보드 2개 + 마우스 1개

    @Mock
    OrderRepository orderRepository;

    @Mock
    DeliveryRepository deliveryRepository;

    @Mock
    StockRepository stockRepository;

    @Mock
    PaymentRepository paymentRepository;

    @Mock
    PgClient pgClient;

    @InjectMocks
    OrderService orderService;

    private Member member() {
        return Member.create("a@example.com", "encoded", "Tester", "010-1234-5678",
                new Address("06236", "Seoul", "101"));
    }

    // 키보드 2개(상품 1), 마우스 1개(상품 2)를 주문한 PENDING 상태의 주문
    private Order order() {
        Order order = Order.create(ORDER_NUMBER, member(), List.of(
                OrderItem.create(1L, "Keyboard", 50000, 2),
                OrderItem.create(2L, "Mouse", 30000, 1)), LocalDateTime.now());
        ReflectionTestUtils.setField(order, "id", 10L);
        return order;
    }

    private void stubFindForUpdate(Order order) {
        given(orderRepository.findForUpdate(ORDER_NUMBER, 1L)).willReturn(Optional.of(order));
    }

    private void stubStockRestore() {
        given(stockRepository.increase(anyLong(), anyInt(), any(LocalDateTime.class))).willReturn(1);
    }

    private void stubDelivery() {
        given(deliveryRepository.findByOrderId(10L)).willReturn(Optional.of(
                Delivery.create(10L, "Receiver", "010-9999-9999", "12345", "Busan", "202")));
    }

    private static void assertErrorCode(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expected);
    }

    @Test
    void cancelOrder_pending_restoresStockWithoutRefund() {
        Order order = order();
        stubFindForUpdate(order);
        stubStockRestore();
        stubDelivery();

        OrderResponse response = orderService.cancelOrder(1L, ORDER_NUMBER);

        assertThat(response.status()).isEqualTo("CANCELED");
        verify(stockRepository).increase(eq(1L), eq(2), any(LocalDateTime.class));
        verify(stockRepository).increase(eq(2L), eq(1), any(LocalDateTime.class));
        // 결제 전 주문은 환불할 것이 없다
        verify(pgClient, never()).refund(anyString(), anyLong());
        verify(paymentRepository, never()).findByOrderId(anyLong());
    }

    @Test
    void cancelOrder_paid_refundsPaymentAndRestoresStock() {
        Order order = order();
        order.markPaid();
        Payment payment = Payment.approved(10L, "key-1", AMOUNT, "TX-1");
        stubFindForUpdate(order);
        stubStockRestore();
        given(paymentRepository.findByOrderId(10L)).willReturn(Optional.of(payment));
        given(pgClient.refund("TX-1", AMOUNT)).willReturn(PgResponse.success("TX-1"));
        stubDelivery();

        OrderResponse response = orderService.cancelOrder(1L, ORDER_NUMBER);

        assertThat(response.status()).isEqualTo("CANCELED");
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        verify(pgClient, times(1)).refund("TX-1", AMOUNT);
        verify(stockRepository).increase(eq(1L), eq(2), any(LocalDateTime.class));
        verify(stockRepository).increase(eq(2L), eq(1), any(LocalDateTime.class));
    }

    @Test
    void cancelOrder_paid_refundRejected_throws() {
        Order order = order();
        order.markPaid();
        Payment payment = Payment.approved(10L, "key-1", AMOUNT, "TX-1");
        stubFindForUpdate(order);
        stubStockRestore();
        given(paymentRepository.findByOrderId(10L)).willReturn(Optional.of(payment));
        given(pgClient.refund("TX-1", AMOUNT)).willReturn(PgResponse.failure());

        assertErrorCode(() -> orderService.cancelOrder(1L, ORDER_NUMBER), ErrorCode.REFUND_FAILED);
        // 환불이 거절되면 결제 상태는 그대로이다 (DB 롤백은 통합 테스트에서 확인한다)
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
    }

    @Test
    void cancelOrder_paid_withoutPaymentRow_throwsInternalError() {
        Order order = order();
        order.markPaid();
        stubFindForUpdate(order);
        stubStockRestore();
        given(paymentRepository.findByOrderId(10L)).willReturn(Optional.empty());

        assertErrorCode(() -> orderService.cancelOrder(1L, ORDER_NUMBER), ErrorCode.INTERNAL_ERROR);
        verify(pgClient, never()).refund(anyString(), anyLong());
    }

    @Test
    void cancelOrder_paid_paymentAlreadyRefunded_throwsWithoutCallingPg() {
        Order order = order();
        order.markPaid();
        Payment payment = Payment.approved(10L, "key-1", AMOUNT, "TX-1");
        payment.refund();
        stubFindForUpdate(order);
        stubStockRestore();
        given(paymentRepository.findByOrderId(10L)).willReturn(Optional.of(payment));

        assertErrorCode(() -> orderService.cancelOrder(1L, ORDER_NUMBER),
                ErrorCode.INVALID_PAYMENT_STATE);
        verify(pgClient, never()).refund(anyString(), anyLong());
    }

    @Test
    void cancelOrder_shipped_throwsAndDoesNotRestoreStockOrRefund() {
        Order order = order();
        order.markPaid();
        order.ship();
        stubFindForUpdate(order);

        assertErrorCode(() -> orderService.cancelOrder(1L, ORDER_NUMBER),
                ErrorCode.INVALID_ORDER_STATE);
        verify(stockRepository, never()).increase(anyLong(), anyInt(), any());
        verify(pgClient, never()).refund(anyString(), anyLong());
    }

    @Test
    void cancelOrder_alreadyCanceled_throwsAndDoesNotRestoreStockTwice() {
        Order order = order();
        order.cancel();
        stubFindForUpdate(order);

        assertErrorCode(() -> orderService.cancelOrder(1L, ORDER_NUMBER),
                ErrorCode.INVALID_ORDER_STATE);
        verify(stockRepository, never()).increase(anyLong(), anyInt(), any());
        verify(pgClient, never()).refund(anyString(), anyLong());
    }

    @Test
    void cancelOrder_otherMembersOrder_throwsNotFound() {
        // 소유자 조건을 쿼리에 넣었기 때문에 남의 주문은 "없는 주문"과 같은 결과가 된다
        given(orderRepository.findForUpdate(ORDER_NUMBER, 2L)).willReturn(Optional.empty());

        assertErrorCode(() -> orderService.cancelOrder(2L, ORDER_NUMBER), ErrorCode.ORDER_NOT_FOUND);
        verify(stockRepository, never()).increase(anyLong(), anyInt(), any());
    }

    @Test
    void cancelOrder_stockRowMissing_throwsInternalError() {
        stubFindForUpdate(order());
        // 갱신된 행이 0건이면 재고 행이 없는 잘못된 데이터이다
        given(stockRepository.increase(anyLong(), anyInt(), any(LocalDateTime.class))).willReturn(0);

        assertErrorCode(() -> orderService.cancelOrder(1L, ORDER_NUMBER), ErrorCode.INTERNAL_ERROR);
    }
}
