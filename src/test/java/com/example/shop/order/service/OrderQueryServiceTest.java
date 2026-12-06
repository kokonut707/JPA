package com.example.shop.order.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.common.response.PageResponse;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.order.domain.Delivery;
import com.example.shop.order.domain.Order;
import com.example.shop.order.domain.OrderItem;
import com.example.shop.order.dto.OrderResponse;
import com.example.shop.order.dto.OrderSummaryResponse;
import com.example.shop.order.repository.DeliveryRepository;
import com.example.shop.order.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class OrderQueryServiceTest {

    @Mock
    OrderRepository orderRepository;

    @Mock
    DeliveryRepository deliveryRepository;

    @InjectMocks
    OrderQueryService orderQueryService;

    private Order order(String orderNumber, OrderItem... items) {
        Member member = Member.create("a@example.com", "encoded", "Tester", "010-1234-5678",
                new Address("06236", "Seoul", "101"));
        Order order = Order.create(orderNumber, member, List.of(items),
                LocalDateTime.of(2026, 12, 6, 10, 0));
        ReflectionTestUtils.setField(order, "id", 1L);
        return order;
    }

    @Test
    void getOrder_returnsOrderWithDelivery() {
        Order order = order("202612060971971",
                OrderItem.create(1L, "Keyboard", 50000, 2),
                OrderItem.create(2L, "Mouse", 30000, 1));
        Delivery delivery = Delivery.create(1L, "Receiver", "010-9999-9999", "12345", "Busan", "202");
        given(orderRepository.findByOrderNumberAndMemberId("202612060971971", 1L))
                .willReturn(Optional.of(order));
        given(deliveryRepository.findByOrderId(1L)).willReturn(Optional.of(delivery));

        OrderResponse response = orderQueryService.getOrder(1L, "202612060971971");

        assertThat(response.orderNumber()).isEqualTo("202612060971971");
        assertThat(response.totalAmount()).isEqualTo(130000);
        assertThat(response.items()).hasSize(2);
        assertThat(response.delivery().receiverName()).isEqualTo("Receiver");
    }

    @Test
    void getOrder_otherMembersOrder_throwsNotFound() {
        // 다른 사람의 주문은 소유자 조건 때문에 조회 결과에서 제외한다
        given(orderRepository.findByOrderNumberAndMemberId("202612060971971", 2L))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> orderQueryService.getOrder(2L, "202612060971971"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_NOT_FOUND);
    }

    @Test
    void getOrders_returnsSummaryWithFirstItemNameAndCount() {
        Order multi = order("202612060971971",
                OrderItem.create(1L, "Keyboard", 50000, 2),
                OrderItem.create(2L, "Mouse", 30000, 1));
        Order single = order("202612060123456", OrderItem.create(2L, "Mouse", 30000, 1));
        PageRequest pageable = PageRequest.of(0, 20);
        given(orderRepository.findByMemberId(1L, pageable))
                .willReturn(new PageImpl<>(List.of(multi, single), pageable, 2));

        PageResponse<OrderSummaryResponse> response = orderQueryService.getOrders(1L, pageable);

        assertThat(response.totalElements()).isEqualTo(2);
        assertThat(response.content().get(0).itemCount()).isEqualTo(2);
        assertThat(response.content().get(0).firstItemName()).isEqualTo("Keyboard");
        assertThat(response.content().get(1).itemCount()).isEqualTo(1);
        assertThat(response.content().get(1).firstItemName()).isEqualTo("Mouse");
    }
}