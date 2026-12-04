package com.example.shop.product.domain;

import com.example.shop.common.entity.BaseTimeEntity;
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
public class Product extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private long price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProductStatus status;

    public static Product create(String name, long price) {
        Product product = new Product();
        product.name = name;
        product.price = price;
        product.status = ProductStatus.ON_SALE;
        return product;
    }

    public void update(String name, long price, ProductStatus status) {
        this.name = name;
        this.price = price;
        this.status = status;
    }

    public void hide() {
        this.status = ProductStatus.HIDDEN;
    }
}