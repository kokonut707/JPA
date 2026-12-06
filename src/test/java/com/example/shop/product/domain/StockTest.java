package com.example.shop.product.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StockTest {

    @Test
    void create_setsProductIdAndQuantity() {
        Stock stock = Stock.create(1L, 10);

        assertThat(stock.getProductId()).isEqualTo(1L);
        assertThat(stock.getQuantity()).isEqualTo(10);
    }
}
