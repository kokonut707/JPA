package com.example.shop.order.repository;

import com.example.shop.order.domain.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    // 주문번호 중복 확인 (무작위 번호를 만들기 때문에 필요)
    boolean existsByOrderNumber(String orderNumber);

    // 상세 조회: 본인의 주문만, 항목을 함께 가져온다
    @EntityGraph(attributePaths = "items")
    Optional<Order> findByOrderNumberAndMemberId(String orderNumber, Long memberId);

    // 목록 조회: 항목은 가져오지 않는다 (의도적으로 N+1을 남겨 두고 6일차에 개선 예정)
    Page<Order> findByMemberId(Long memberId, Pageable pageable);
}