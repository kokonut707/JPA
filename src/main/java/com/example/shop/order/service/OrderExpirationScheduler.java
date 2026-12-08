package com.example.shop.order.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

// 주기적으로 미결제 주문 취소를 실행한다.
// 서버가 여러 대여도 안전하다: 주문 행을 잠그고 상태를 다시 확인하므로 같은 주문을 두 번 취소하지 않는다
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.order.expiration", name = "scheduler-enabled",
        havingValue = "true", matchIfMissing = true)
public class OrderExpirationScheduler {

    private final OrderExpirationService expirationService;

    // fixedDelay: 이전 실행이 끝난 뒤 간격을 센다. 실행이 길어져도 두 실행이 겹치지 않는다
    @Scheduled(fixedDelayString = "${app.order.expiration.interval-seconds:300}",
            initialDelayString = "${app.order.expiration.interval-seconds:300}",
            timeUnit = TimeUnit.SECONDS)
    public void run() {
        expirationService.expireUnpaidOrders(LocalDateTime.now());
    }
}
