package com.example.shop.order.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.order.domain.Delivery;
import com.example.shop.order.domain.DeliveryStatus;
import com.example.shop.order.domain.Order;
import com.example.shop.order.domain.OrderItem;
import com.example.shop.order.dto.OrderResponse;
import com.example.shop.order.repository.DeliveryRepository;
import com.example.shop.order.repository.OrderRepository;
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
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OrderFulfillmentServiceTest {

    private static final String ORDER_NUMBER = "202612070000002";

    @Mock
    OrderRepository orderRepository;

    @Mock
    DeliveryRepository deliveryRepository;

    @InjectMocks
    OrderFulfillmentService fulfillmentService;

    private Member member() {
        return Member.create("a@example.com", "encoded", "Tester", "010-1234-5678",
                new Address("06236", "Seoul", "101"));
    }

    // 키보드 2개를 주문한 PENDING 상태의 주문
    private Order order() {
        Order order = Order.create(ORDER_NUMBER, member(),
                List.of(OrderItem.create(1L, "Keyboard", 50000, 2)), LocalDateTime.now());
        ReflectionTestUtils.setField(order, "id", 10L);
        return order;
    }

    private Delivery delivery() {
        return Delivery.create(10L, "Receiver", "010-9999-9999", "12345", "Busan", "202");
    }

    private void stubOrder(Order order) {
        given(orderRepository.findByOrderNumberForUpdate(ORDER_NUMBER)).willReturn(Optional.of(order));
    }

    private void stubDelivery(Delivery delivery) {
        given(deliveryRepository.findByOrderId(10L)).willReturn(Optional.of(delivery));
    }

    private static void assertErrorCode(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expected);
    }

    @Test
    void ship_paidOrder_changesOrderAndDeliveryTogether() {
        Order order = order();
        order.markPaid();
        stubOrder(order);
        stubDelivery(delivery());

        OrderResponse response = fulfillmentService.ship(ORDER_NUMBER);

        assertThat(response.status()).isEqualTo("SHIPPED");
        assertThat(response.delivery().status()).isEqualTo("SHIPPING");
    }

    @Test
    void ship_pendingOrder_throwsBeforeTouchingDelivery() {
        stubOrder(order());

        assertErrorCode(() -> fulfillmentService.ship(ORDER_NUMBER), ErrorCode.INVALID_ORDER_STATE);
        verify(deliveryRepository, never()).findByOrderId(10L);
    }

    @Test
    void ship_canceledOrder_throws() {
        Order order = order();
        order.cancel();
        stubOrder(order);

        assertErrorCode(() -> fulfillmentService.ship(ORDER_NUMBER), ErrorCode.INVALID_ORDER_STATE);
    }

    @Test
    void ship_alreadyShipped_throws() {
        Order order = order();
        order.markPaid();
        order.ship();
        stubOrder(order);

        assertErrorCode(() -> fulfillmentService.ship(ORDER_NUMBER), ErrorCode.INVALID_ORDER_STATE);
    }

    @Test
    void deliver_shippedOrder_changesOrderAndDeliveryTogether() {
        Order order = order();
        order.markPaid();
        order.ship();
        Delivery delivery = delivery();
        delivery.ship();
        stubOrder(order);
        stubDelivery(delivery);

        OrderResponse response = fulfillmentService.deliver(ORDER_NUMBER);

        assertThat(response.status()).isEqualTo("DELIVERED");
        assertThat(response.delivery().status()).isEqualTo("DELIVERED");
    }

    @Test
    void deliver_paidOrderNotShippedYet_throws() {
        Order order = order();
        order.markPaid();
        stubOrder(order);

        assertErrorCode(() -> fulfillmentService.deliver(ORDER_NUMBER), ErrorCode.INVALID_ORDER_STATE);
        verify(deliveryRepository, never()).findByOrderId(10L);
    }

    @Test
    void ship_unknownOrder_throwsNotFound() {
        given(orderRepository.findByOrderNumberForUpdate(ORDER_NUMBER)).willReturn(Optional.empty());

        assertErrorCode(() -> fulfillmentService.ship(ORDER_NUMBER), ErrorCode.ORDER_NOT_FOUND);
    }

    @Test
    void ship_deliveryAlreadyAdvanced_throwsInvalidDeliveryState() {
        // 주문과 배송 상태가 어긋난 잘못된 데이터. 조용히 넘어가지 않고 예외로 롤백한다
        Order order = order();
        order.markPaid();
        Delivery delivery = delivery();
        delivery.ship();
        stubOrder(order);
        stubDelivery(delivery);

        assertErrorCode(() -> fulfillmentService.ship(ORDER_NUMBER), ErrorCode.INVALID_DELIVERY_STATE);
        assertThat(delivery.getStatus()).isEqualTo(DeliveryStatus.SHIPPING);
    }

    @Test
    void ship_deliveryRowMissing_throwsInternalError() {
        Order order = order();
        order.markPaid();
        stubOrder(order);
        given(deliveryRepository.findByOrderId(10L)).willReturn(Optional.empty());

        assertErrorCode(() -> fulfillmentService.ship(ORDER_NUMBER), ErrorCode.INTERNAL_ERROR);
    }
}
