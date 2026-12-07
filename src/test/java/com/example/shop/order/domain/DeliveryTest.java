package com.example.shop.order.domain;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeliveryTest {

    private Delivery delivery() {
        return Delivery.create(10L, "Receiver", "010-9999-9999", "12345", "Busan", "202");
    }

    private static void assertErrorCode(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expected);
    }

    @Test
    void create_startsAsReady() {
        assertThat(delivery().getStatus()).isEqualTo(DeliveryStatus.READY);
    }

    @Test
    void ship_thenDeliver_followsTheFlow() {
        Delivery delivery = delivery();

        delivery.ship();
        assertThat(delivery.getStatus()).isEqualTo(DeliveryStatus.SHIPPING);

        delivery.deliver();
        assertThat(delivery.getStatus()).isEqualTo(DeliveryStatus.DELIVERED);
    }

    @Test
    void deliver_beforeShipping_throws() {
        Delivery delivery = delivery();

        assertErrorCode(delivery::deliver, ErrorCode.INVALID_DELIVERY_STATE);
        assertThat(delivery.getStatus()).isEqualTo(DeliveryStatus.READY);
    }

    @Test
    void ship_twice_throws() {
        Delivery delivery = delivery();
        delivery.ship();

        assertErrorCode(delivery::ship, ErrorCode.INVALID_DELIVERY_STATE);
    }

    @Test
    void anyChange_afterDelivered_throws() {
        Delivery delivery = delivery();
        delivery.ship();
        delivery.deliver();

        assertErrorCode(delivery::ship, ErrorCode.INVALID_DELIVERY_STATE);
        assertErrorCode(delivery::deliver, ErrorCode.INVALID_DELIVERY_STATE);
    }

    // 상태 전이 조합 9가지를 모두 확인한다
    @ParameterizedTest
    @CsvSource({
            "READY,     READY,     false",
            "READY,     SHIPPING,  true",
            "READY,     DELIVERED, false",
            "SHIPPING,  READY,     false",
            "SHIPPING,  SHIPPING,  false",
            "SHIPPING,  DELIVERED, true",
            "DELIVERED, READY,     false",
            "DELIVERED, SHIPPING,  false",
            "DELIVERED, DELIVERED, false"
    })
    void canTransitionTo_coversAllCombinations(DeliveryStatus from, DeliveryStatus to,
                                               boolean expected) {
        assertThat(from.canTransitionTo(to)).isEqualTo(expected);
    }
}
