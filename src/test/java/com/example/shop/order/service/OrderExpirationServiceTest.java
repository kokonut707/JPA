package com.example.shop.order.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.order.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OrderExpirationServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 8, 12, 0);
    private static final LocalDateTime THRESHOLD = NOW.minusMinutes(30);

    @Mock
    OrderRepository orderRepository;

    @Mock
    OrderService orderService;

    OrderExpirationService expirationService;

    @BeforeEach
    void setUp() {
        OrderExpirationProperties properties = new OrderExpirationProperties(true, 30, 100, 300);
        expirationService = new OrderExpirationService(orderRepository, orderService, properties);
    }

    @Test
    void queriesWithThirtyMinuteThresholdAndBatchSize() {
        given(orderRepository.findExpiredPendingOrderNumbers(any(), any())).willReturn(List.of());

        int canceled = expirationService.expireUnpaidOrders(NOW);

        assertThat(canceled).isZero();
        verify(orderRepository).findExpiredPendingOrderNumbers(THRESHOLD, PageRequest.of(0, 100));
    }

    @Test
    void oneFailure_doesNotStopTheOtherOrders() {
        given(orderRepository.findExpiredPendingOrderNumbers(any(), any()))
                .willReturn(List.of("A", "B", "C"));
        given(orderService.expireIfUnpaid("A", THRESHOLD)).willReturn(true);
        // 가운데 주문이 예외로 실패해도
        given(orderService.expireIfUnpaid("B", THRESHOLD))
                .willThrow(new BusinessException(ErrorCode.INTERNAL_ERROR));
        // 그 뒤의 주문까지 계속 처리해야 한다
        given(orderService.expireIfUnpaid("C", THRESHOLD)).willReturn(true);

        int canceled = expirationService.expireUnpaidOrders(NOW);

        assertThat(canceled).isEqualTo(2);
        verify(orderService).expireIfUnpaid(eq("C"), eq(THRESHOLD));
    }

    @Test
    void ordersSkippedByTheService_areNotCounted() {
        // 조회한 뒤 결제된 주문은 expireIfUnpaid가 false를 돌려주고, 취소 수에 세지 않는다
        given(orderRepository.findExpiredPendingOrderNumbers(any(), any()))
                .willReturn(List.of("A", "B"));
        given(orderService.expireIfUnpaid("A", THRESHOLD)).willReturn(false);
        given(orderService.expireIfUnpaid("B", THRESHOLD)).willReturn(true);

        assertThat(expirationService.expireUnpaidOrders(NOW)).isEqualTo(1);
    }
}
