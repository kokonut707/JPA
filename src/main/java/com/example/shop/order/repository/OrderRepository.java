package com.example.shop.order.repository;

import com.example.shop.order.domain.Order;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<Order, Long> {

    // 주문번호 중복 확인 (무작위 번호를 만들기 때문에 필요)
    boolean existsByOrderNumber(String orderNumber);
}