package com.example.shop.order.domain;

import com.example.shop.common.entity.BaseTimeEntity;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Delivery extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 주문과 1:1. 연관관계 대신 ID만 보관한다
    @Column(nullable = false, unique = true)
    private Long orderId;

    // 받는 사람과 주소는 주문 시점 값을 복사한다. 이후 회원 프로필이 바뀌어도 이 값은 변하지 않는다
    @Column(nullable = false)
    private String receiverName;

    @Column(nullable = false)
    private String receiverPhone;

    @Column(nullable = false)
    private String zipcode;

    @Column(nullable = false)
    private String address1;

    private String address2;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DeliveryStatus status;

    public static Delivery create(Long orderId, String receiverName, String receiverPhone,
                                  String zipcode, String address1, String address2) {
        Delivery delivery = new Delivery();
        delivery.orderId = orderId;
        delivery.receiverName = receiverName;
        delivery.receiverPhone = receiverPhone;
        delivery.zipcode = zipcode;
        delivery.address1 = address1;
        delivery.address2 = address2;
        delivery.status = DeliveryStatus.READY;
        return delivery;
    }

    public void ship() {
        changeStatus(DeliveryStatus.SHIPPING);
    }

    public void deliver() {
        changeStatus(DeliveryStatus.DELIVERED);
    }

    // 허용되지 않은 변경은 예외로 처리
    private void changeStatus(DeliveryStatus next) {
        if (!this.status.canTransitionTo(next)) {
            throw new BusinessException(ErrorCode.INVALID_DELIVERY_STATE);
        }
        this.status = next;
    }
}