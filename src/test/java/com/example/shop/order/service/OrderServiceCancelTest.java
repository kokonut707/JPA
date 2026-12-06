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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OrderServiceCancelTest {

    private static final String ORDER_NUMBER = "202612060000001";

    @Mock
    OrderRepository orderRepository;

    @Mock
    DeliveryRepository deliveryRepository;

    @Mock
    StockRepository stockRepository;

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

    @Test
    void cancelOrder_pending_restoresStockForEachItem() {
        Order order = order();
        stubFindForUpdate(order);
        given(stockRepository.increase(anyLong(), anyInt(), any(LocalDateTime.class))).willReturn(1);
        given(deliveryRepository.findByOrderId(10L)).willReturn(Optional.of(
                Delivery.create(10L, "Receiver", "010-9999-9999", "12345", "Busan", "202")));

        OrderResponse response = orderService.cancelOrder(1L, ORDER_NUMBER);

        assertThat(response.status()).isEqualTo("CANCELED");
        verify(stockRepository).increase(eq(1L), eq(2), any(LocalDateTime.class));
        verify(stockRepository).increase(eq(2L), eq(1), any(LocalDateTime.class));
    }

    @Test
    void cancelOrder_paid_isAllowed() {
        Order order = order();
        order.markPaid();
        stubFindForUpdate(order);
        given(stockRepository.increase(anyLong(), anyInt(), any(LocalDateTime.class))).willReturn(1);
        given(deliveryRepository.findByOrderId(10L)).willReturn(Optional.of(
                Delivery.create(10L, "Receiver", "010-9999-9999", "12345", "Busan", "202")));

        OrderResponse response = orderService.cancelOrder(1L, ORDER_NUMBER);

        assertThat(response.status()).isEqualTo("CANCELED");
    }

    @Test
    void cancelOrder_shipped_throwsAndDoesNotRestoreStock() {
        Order order = order();
        order.markPaid();
        order.ship();
        stubFindForUpdate(order);

        assertThatThrownBy(() -> orderService.cancelOrder(1L, ORDER_NUMBER))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ORDER_STATE);
        verify(stockRepository, never()).increase(anyLong(), anyInt(), any());
    }

    @Test
    void cancelOrder_alreadyCanceled_throwsAndDoesNotRestoreStockTwice() {
        Order order = order();
        order.cancel();
        stubFindForUpdate(order);

        assertThatThrownBy(() -> orderService.cancelOrder(1L, ORDER_NUMBER))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ORDER_STATE);
        verify(stockRepository, never()).increase(anyLong(), anyInt(), any());
    }

    @Test
    void cancelOrder_otherMembersOrder_throwsNotFound() {
        // 소유자 조건을 쿼리에 넣었기 때문에 남의 주문은 "없는 주문"과 같은 결과가 된다
        given(orderRepository.findForUpdate(ORDER_NUMBER, 2L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.cancelOrder(2L, ORDER_NUMBER))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_NOT_FOUND);
        verify(stockRepository, never()).increase(anyLong(), anyInt(), any());
    }

    @Test
    void cancelOrder_stockRowMissing_throwsInternalError() {
        stubFindForUpdate(order());
        // 갱신된 행이 0건이면 재고 행이 없는 잘못된 데이터이다
        given(stockRepository.increase(anyLong(), anyInt(), any(LocalDateTime.class))).willReturn(0);

        assertThatThrownBy(() -> orderService.cancelOrder(1L, ORDER_NUMBER))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INTERNAL_ERROR);
    }
}
