package com.example.shop.order.domain;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    private Member member() {
        return Member.create("a@example.com", "encoded", "Tester", "010-0000-0000",
                new Address("06236", "Seoul", "101"));
    }

    private static final LocalDateTime ORDERED_AT = LocalDateTime.of(2026, 10, 8, 10, 0);

    private Order newOrder() {
        return Order.create("202610080971971", member(), List.of(
                OrderItem.create(1L, "Keyboard", 50000, 2),
                OrderItem.create(2L, "Mouse", 30000, 1)), ORDERED_AT);
    }

    @Test
    void create_setsPendingStatusAndTotalAmount() {
        Order order = newOrder();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getTotalAmount()).isEqualTo(130000);   // 50000*2 + 30000*1
        assertThat(order.getItems()).hasSize(2);
        assertThat(order.getOrderedAt()).isEqualTo(ORDERED_AT);
    }

    @Test
    void create_linksItemsToOrder() {
        Order order = newOrder();

        assertThat(order.getItems()).allSatisfy(item -> assertThat(item.getOrder()).isSameAs(order));
    }

    @Test
    void create_withoutItems_throws() {
        assertThatThrownBy(() -> Order.create("202610080971971", member(), List.of(), ORDERED_AT))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT);
    }

    @Test
    void normalFlow_pendingToDelivered() {
        Order order = newOrder();

        order.markPaid();
        order.ship();
        order.deliver();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
    }

    @Test
    void cancel_fromPendingAndPaid_succeeds() {
        Order pending = newOrder();
        pending.cancel();
        assertThat(pending.getStatus()).isEqualTo(OrderStatus.CANCELED);

        Order paid = newOrder();
        paid.markPaid();
        paid.cancel();
        assertThat(paid.getStatus()).isEqualTo(OrderStatus.CANCELED);
    }

    @Test
    void cancel_afterShipped_throws() {
        Order order = newOrder();
        order.markPaid();
        order.ship();

        assertThatThrownBy(order::cancel)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ORDER_STATE);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.SHIPPED);   // 실패해도 상태는 그대로
    }

    @Test
    void pay_twice_throws() {
        Order order = newOrder();
        order.markPaid();

        assertThatThrownBy(order::markPaid)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ORDER_STATE);
    }

    @Test
    void canceledOrder_cannotBePaid() {
        Order order = newOrder();
        order.cancel();

        assertThatThrownBy(order::markPaid)
                .isInstanceOf(BusinessException.class);
    }
}