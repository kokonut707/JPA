package com.example.shop.order.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

// 미결제 주문 자동 취소 설정 (application.yml의 app.order.expiration)
@ConfigurationProperties(prefix = "app.order.expiration")
public record OrderExpirationProperties(
        boolean schedulerEnabled,   // false면 스케줄러를 만들지 않는다 (테스트에서 종료)
        long unpaidMinutes,         // 이 시간이 지나도 결제되지 않은 주문을 취소한다
        int batchSize,              // 한 번 실행에서 처리하는 최대 주문 수
        long intervalSeconds) {     // 실행이 끝난 뒤 다음 실행까지의 간격
}
