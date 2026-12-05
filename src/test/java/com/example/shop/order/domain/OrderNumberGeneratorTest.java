package com.example.shop.order.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class OrderNumberGeneratorTest {

    private static final LocalDate DATE = LocalDate.of(2026, 10, 8);

    @Test
    void generate_isFifteenDigitsStartingWithGivenDate() {
        String number = OrderNumberGenerator.generate(DATE);

        assertThat(number).matches("\\d{15}");
        assertThat(number).startsWith("20261008");
    }

    @Test
    void generate_keepsSevenDigitSuffixEvenWithLeadingZeros() {
        // 여러 번 만들어 보면 접미사가 0으로 시작하는 경우도 항상 15자리다
        for (int i = 0; i < 1000; i++) {
            assertThat(OrderNumberGenerator.generate(DATE)).hasSize(15);
        }
    }
}