package com.example.shop.order.domain;

import com.example.shop.common.entity.BaseTimeEntity;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderItem extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    // 상품은 ID만 보관한다. 이름과 단가는 주문 시점 값을 스냅샷한다
    @Column(nullable = false)
    private Long productId;

    @Column(nullable = false)
    private String productName;

    @Column(nullable = false)
    private long unitPrice;

    @Column(nullable = false)
    private int quantity;

    public static OrderItem create(Long productId, String productName, long unitPrice, int quantity) {
        if (quantity < 1 || unitPrice < 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        OrderItem item = new OrderItem();
        item.productId = productId;
        item.productName = productName;
        item.unitPrice = unitPrice; // 단가
        item.quantity = quantity;
        return item;
    }

    public long getLineAmount() {
        return unitPrice * quantity;  // lineAmount = 단가 × 수량
    }

    // Order.create에서만 호출한다 (양방향 연관관계의 연결)
    void assignOrder(Order order) {
        this.order = order;
    }
}