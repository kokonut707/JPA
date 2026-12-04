package com.example.shop.cart.domain;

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
public class CartItem extends BaseTimeEntity {

    // 한 상품당 담을 수 있는 최대 수량
    public static final int MAX_QUANTITY = 999;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    @Column(nullable = false)
    private Long productId;

    @Column(nullable = false)
    private int quantity;

    public static CartItem create(Long memberId, Long productId, int quantity) {
        CartItem item = new CartItem();
        item.memberId = memberId;
        item.productId = productId;
        item.quantity = quantity;
        return item;
    }

    // 같은 상품을 다시 담으면 수량을 합산한다
    public void addQuantity(int amount) {
        int sum = this.quantity + amount;
        if (sum > MAX_QUANTITY) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        this.quantity = sum;
    }

    public void changeQuantity(int quantity) {
        this.quantity = quantity;
    }
}