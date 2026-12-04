package com.example.shop.product.dto;

import com.example.shop.product.domain.Product;
import com.example.shop.product.domain.ProductStatus;

public record ProductResponse(Long id, String name, long price, ProductStatus status, int stock) {

    public static ProductResponse of(Product product, int stock) {
        return new ProductResponse(product.getId(), product.getName(),
                product.getPrice(), product.getStatus(), stock);
    }
}