package com.example.shop.product.domain;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockTest {

    @Test
    void decrease_reducesQuantity() {
        Stock stock = Stock.create(1L, 10);

        stock.decrease(3);

        assertThat(stock.getQuantity()).isEqualTo(7);
    }

    @Test
    void decrease_exactlyAllStock_succeeds() {
        Stock stock = Stock.create(1L, 5);

        stock.decrease(5);

        assertThat(stock.getQuantity()).isZero();
    }

    @Test
    void decrease_moreThanStock_throwsAndKeepsQuantity() {
        Stock stock = Stock.create(1L, 2);

        assertThatThrownBy(() -> stock.decrease(3))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.OUT_OF_STOCK);
        assertThat(stock.getQuantity()).isEqualTo(2);
    }

    @Test
    void decrease_nonPositiveAmount_throws() {
        Stock stock = Stock.create(1L, 10);

        assertThatThrownBy(() -> stock.decrease(0)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> stock.decrease(-1)).isInstanceOf(BusinessException.class);
    }

    @Test
    void increase_restoresQuantity() {
        Stock stock = Stock.create(1L, 5);

        stock.increase(2);

        assertThat(stock.getQuantity()).isEqualTo(7);
    }
}