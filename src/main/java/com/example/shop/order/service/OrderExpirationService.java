package com.example.shop.order.service;

import com.example.shop.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

// 결제 기한이 지난 미결제 주문을 찾아 취소한다.
// 이 클래스는 트랜잭션을 열지 않는다. 주문마다 OrderService가 별도 트랜잭션으로 처리하므로, 한 주문이 실패해도 이미 취소한 주문과 나머지 주문에는 영향이 없다
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderExpirationService {

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final OrderExpirationProperties properties;

    // 이번 실행에서 취소한 주문 수를 return한다. 기한이 지난 주문이 batchSize보다 많으면 다음 실행에서 이어서 처리한다
    public int expireUnpaidOrders(LocalDateTime now) {
        LocalDateTime threshold = now.minusMinutes(properties.unpaidMinutes());
        List<String> orderNumbers = orderRepository.findExpiredPendingOrderNumbers(
                threshold, PageRequest.of(0, properties.batchSize()));

        int canceled = 0;
        for (String orderNumber : orderNumbers) {
            try {
                if (orderService.expireIfUnpaid(orderNumber, threshold)) {
                    canceled++;
                }
            } catch (Exception e) {
                // 한 건의 실패가 나머지 주문의 처리를 막지 않도록 기록만 하고 계속한다
                log.warn("Failed to cancel unpaid order {}", orderNumber, e);
            }
        }
        if (canceled > 0) {
            log.info("Canceled {} unpaid order(s) older than {} minutes",
                    canceled, properties.unpaidMinutes());
        }
        return canceled;
    }
}
