package com.example.shop.order.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.common.response.PageResponse;
import com.example.shop.order.domain.Delivery;
import com.example.shop.order.domain.Order;
import com.example.shop.order.dto.OrderResponse;
import com.example.shop.order.dto.OrderSummaryResponse;
import com.example.shop.order.repository.DeliveryRepository;
import com.example.shop.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderQueryService {

    private final OrderRepository orderRepository;
    private final DeliveryRepository deliveryRepository;

    public OrderResponse getOrder(Long memberId, String orderNumber) {
        Order order = orderRepository.findByOrderNumberAndMemberId(orderNumber, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        // 주문에는 항상 배송 정보가 함께 저장된다. (없으면 잘못된 데이터)
        Delivery delivery = deliveryRepository.findByOrderId(order.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR));
        return OrderResponse.of(order, delivery);
    }

    public PageResponse<OrderSummaryResponse> getOrders(Long memberId, Pageable pageable) {
        Page<Order> page = orderRepository.findByMemberId(memberId, pageable);
        return PageResponse.from(page.map(OrderSummaryResponse::from));
    }
}