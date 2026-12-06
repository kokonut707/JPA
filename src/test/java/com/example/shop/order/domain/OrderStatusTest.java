package com.example.shop.order.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static com.example.shop.order.domain.OrderStatus.CANCELED;
import static com.example.shop.order.domain.OrderStatus.DELIVERED;
import static com.example.shop.order.domain.OrderStatus.PAID;
import static com.example.shop.order.domain.OrderStatus.PENDING;
import static com.example.shop.order.domain.OrderStatus.SHIPPED;
import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    // 상태 전이 명세표: 여기에 없는 전이는 모두 불가능해야 한다
    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = Map.of(
            PENDING, EnumSet.of(PAID, CANCELED),
            PAID, EnumSet.of(SHIPPED, CANCELED),
            SHIPPED, EnumSet.of(DELIVERED),
            DELIVERED, EnumSet.noneOf(OrderStatus.class),
            CANCELED, EnumSet.noneOf(OrderStatus.class));

    static Stream<Arguments> allCombinations() {
        return Stream.of(OrderStatus.values())
                .flatMap(from -> Stream.of(OrderStatus.values())
                        .map(to -> Arguments.of(from, to, ALLOWED.get(from).contains(to))));
    }

    @ParameterizedTest(name = "{0} -> {1} = {2}")
    @MethodSource("allCombinations")
    void canTransitionTo_matchesSpecification(OrderStatus from, OrderStatus to, boolean expected) {
        assertThat(from.canTransitionTo(to)).isEqualTo(expected);
    }
}