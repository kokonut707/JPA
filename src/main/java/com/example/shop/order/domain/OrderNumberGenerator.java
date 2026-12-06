package com.example.shop.order.domain;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

// 주문번호 형식: yyyyMMdd(주문일자) + 무작위 숫자 7자리 (총 15자리, 예: 202610080971971)
public final class OrderNumberGenerator {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final SecureRandom RANDOM = new SecureRandom();

    private OrderNumberGenerator() {
    }

    // 날짜는 주문 시각에 이미 생성된 값을 인자로 받는다
    public static String generate(LocalDate orderDate) {
        // 0~9999999 사이 값을 7자리로 채운다 (앞이 0이어도 7자리 유지)
        int suffix = RANDOM.nextInt(10_000_000);
        return orderDate.format(DATE) + String.format("%07d", suffix);
    }
}
