package com.example.shop.order.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.order.domain.Delivery;
import com.example.shop.order.domain.Order;
import com.example.shop.order.dto.OrderResponse;
import com.example.shop.order.repository.DeliveryRepository;
import com.example.shop.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 출고와 배송 완료 처리 (관리자 기능). 주문 상태와 배송 상태는 항상 같은 트랜잭션에서 함께 바꾼다
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderFulfillmentService {

    private final OrderRepository orderRepository;
    private final DeliveryRepository deliveryRepository;

    // 결제 완료(PAID) 주문을 출고한다: 주문 SHIPPED, 배송 SHIPPING
    @Transactional
    public OrderResponse ship(String orderNumber) {
        Order order = findForUpdate(orderNumber);
        order.ship();                       // PAID가 아니면 INVALID_ORDER_STATE
        Delivery delivery = findDelivery(order);
        delivery.ship();                    // 주문과 배송 상태가 어긋나 있으면 INVALID_DELIVERY_STATE
        return OrderResponse.of(order, delivery);
    }

    // 배송 중(SHIPPED) 주문을 배송 완료 처리한다: 주문 DELIVERED, 배송 DELIVERED
    @Transactional
    public OrderResponse deliver(String orderNumber) {
        Order order = findForUpdate(orderNumber);
        order.deliver();                    // SHIPPED가 아니면 INVALID_ORDER_STATE
        Delivery delivery = findDelivery(order);
        delivery.deliver();
        return OrderResponse.of(order, delivery);
    }

    // 주문 행을 잠가서 읽는다. 같은 주문의 취소, 출고가 동시에 와도 한 번에 하나씩 처리된다
    private Order findForUpdate(String orderNumber) {
        return orderRepository.findByOrderNumberForUpdate(orderNumber)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
    }

    // 주문에는 항상 배송 정보가 함께 저장된다. (없으면 잘못된 데이터)
    private Delivery findDelivery(Order order) {
        return deliveryRepository.findByOrderId(order.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR));
    }
}
