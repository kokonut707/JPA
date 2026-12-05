package com.example.shop.order.domain;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.product.domain.Product;
import com.example.shop.product.domain.ProductStatus;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderItemTest {

    // 가격 스냅샷 테스트
    @Test
    void priceSnapshot_isNotAffectedByLaterProductPriceChange() {
        Product product = Product.create("Keyboard", 50000);
        ReflectionTestUtils.setField(product, "id", 1L);

        // 주문 시점의 상품 이름과 가격을 복사해서 항목을 만든다
        OrderItem item = OrderItem.create(product.getId(), product.getName(), product.getPrice(), 2);
        Order order = Order.create("202610080971971",
                Member.create("a@example.com", "encoded", "Tester", null, new Address("06236", "Seoul", null)),
                List.of(item), LocalDateTime.of(2026, 12, 4, 10, 0));

        // 주문 후 상품의 이름과 가격이 바뀐다
        product.update("Keyboard v2", 80000, ProductStatus.ON_SALE);

        // 주문 항목과 합계는 주문 당시 값을 유지한다
        assertThat(item.getProductName()).isEqualTo("Keyboard");
        assertThat(item.getUnitPrice()).isEqualTo(50000);
        assertThat(item.getLineAmount()).isEqualTo(100000);
        assertThat(order.getTotalAmount()).isEqualTo(100000);
    }

    @Test
    void create_withInvalidQuantity_throws() {
        assertThatThrownBy(() -> OrderItem.create(1L, "Keyboard", 50000, 0))
                .isInstanceOf(BusinessException.class);
    }
}