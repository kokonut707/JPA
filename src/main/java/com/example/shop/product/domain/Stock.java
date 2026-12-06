package com.example.shop.product.domain;

import com.example.shop.common.entity.BaseTimeEntity;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Stock extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long productId;

    @Column(nullable = false)
    private int quantity;

    public static Stock create(Long productId, int quantity) {
        Stock stock = new Stock();
        stock.productId = productId;
        stock.quantity = quantity;
        return stock;
    }

    // 재고 차감. (3일차는 락 없이 구현)
    // 4일차에 이 상태에서 초과 판매가 생기는 것을 재현하고 락으로 해결한다
    public void decrease(int amount) {
        if (amount < 1) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        if (this.quantity < amount) {
            throw new BusinessException(ErrorCode.OUT_OF_STOCK);
        }
        this.quantity -= amount;
    }

    // 주문 취소 시 재고 복원 (4일차에서 사용)
    public void increase(int amount) {
        if (amount < 1) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        this.quantity += amount;
    }
}