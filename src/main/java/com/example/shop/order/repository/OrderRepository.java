package com.example.shop.order.repository;

import com.example.shop.order.domain.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    // 주문번호 중복 확인 (무작위 번호를 만들기 때문에 필요)
    boolean existsByOrderNumber(String orderNumber);

    // 상세 조회: 본인의 주문만, 항목을 함께 가져온다
    @EntityGraph(attributePaths = "items")
    Optional<Order> findByOrderNumberAndMemberId(String orderNumber, Long memberId);

    // 취소용: 본인의 주문 행을 쓰기 잠금(SELECT ... FOR UPDATE)으로 읽는다.
    // 같은 주문을 동시에 취소하면 한 요청만 먼저 처리하고, 나머지는 기다렸다가 취소된 상태를 읽는다.
    // 항목은 잠금 쿼리에 조인하지 않고, 필요할 때 같은 트랜잭션에서 읽는다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.orderNumber = :orderNumber and o.member.id = :memberId")
    Optional<Order> findForUpdate(@Param("orderNumber") String orderNumber,
                                  @Param("memberId") Long memberId);

    // 관리자용(출고, 배송 완료): 소유자와 상관없이 주문번호로 주문 행을 잠가서 읽는다.
    // 같은 주문의 취소, 출고와 동시에 들어와도 한 번에 하나씩만 처리된다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.orderNumber = :orderNumber")
    Optional<Order> findByOrderNumberForUpdate(@Param("orderNumber") String orderNumber);

    // 목록 조회: 항목은 가져오지 않고, 응답을 만들 때 @BatchSize로 한꺼번에 읽는다 (N+1 해결)
    Page<Order> findByMemberId(Long memberId, Pageable pageable);

    // 자동 취소용: 결제 기한(threshold)이 지난 미결제 주문의 번호를 오래된 순으로 조회한다. 잠금은 걸지 않는다.
    // 실제 취소할 때 주문 행을 잠그고 상태를 다시 확인하므로, 여기서 읽은 뒤 상태가 바뀌어도 안전하다
    @Query("select o.orderNumber from Order o "
            + "where o.status = com.example.shop.order.domain.OrderStatus.PENDING "
            + "and o.orderedAt < :threshold order by o.orderedAt asc")
    List<String> findExpiredPendingOrderNumbers(@Param("threshold") LocalDateTime threshold,
                                                Pageable pageable);
}
