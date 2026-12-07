package com.example.shop.order.domain;

import com.example.shop.common.entity.BaseTimeEntity;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Member;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String orderNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    @Column(nullable = false)
    private long totalAmount;

    @Column(nullable = false)
    private LocalDateTime orderedAt;

    // 주문 항목은 주문과 생명주기를 같이 한다 (주문 저장 시 함께 저장)
    // 항상 같은 순서로 읽히도록 id 오름차순으로 정렬한다
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    @OrderBy("id ASC")
    // 목록 조회에서 항목을 주문마다 따로 읽지 않고, 페이지의 주문 ID를 모아 IN 쿼리로 한 번에 읽는다 (N+1 방지)
    // 컬렉션 fetch join은 페이징이 메모리에서 처리되므로 쓰지 않는다
    @BatchSize(size = 100)
    private List<OrderItem> items = new ArrayList<>();

    public static Order create(String orderNumber, Member member, List<OrderItem> items,
                               LocalDateTime orderedAt) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        Order order = new Order();
        order.orderNumber = orderNumber;
        order.member = member;
        order.status = OrderStatus.PENDING;
        order.orderedAt = orderedAt;   // 호출한 쪽에서 넘어온 값을 그대로 쓴다
        for (OrderItem item : items) {
            item.assignOrder(order);
            order.items.add(item);
        }
        // 합계는 항목의 스냅샷 가격으로 계산해 저장한다
        order.totalAmount = items.stream().mapToLong(OrderItem::getLineAmount).sum();
        return order;
    }

    public void markPaid() {
        changeStatus(OrderStatus.PAID);
    }

    public void ship() {
        changeStatus(OrderStatus.SHIPPED);
    }

    public void deliver() {
        changeStatus(OrderStatus.DELIVERED);
    }

    public void cancel() {
        changeStatus(OrderStatus.CANCELED);
    }

    // 허용되지 않은 변경은 예외로 처리
    private void changeStatus(OrderStatus next) {
        if (!this.status.canTransitionTo(next)) {
            throw new BusinessException(ErrorCode.INVALID_ORDER_STATE);
        }
        this.status = next;
    }
}