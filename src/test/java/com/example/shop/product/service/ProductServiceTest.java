package com.example.shop.product.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.product.domain.Product;
import com.example.shop.product.domain.ProductStatus;
import com.example.shop.product.domain.Stock;
import com.example.shop.product.dto.ProductCreateRequest;
import com.example.shop.product.dto.ProductResponse;
import com.example.shop.product.repository.ProductRepository;
import com.example.shop.product.repository.StockRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    ProductRepository productRepository;

    @Mock
    StockRepository stockRepository;

    @InjectMocks
    ProductService productService;

    @Test
    void create_savesProductAndStock() {
        given(productRepository.save(any(Product.class))).willAnswer(invocation -> {
            Product product = invocation.getArgument(0);
            ReflectionTestUtils.setField(product, "id", 1L);
            return product;
        });
        given(stockRepository.save(any(Stock.class)))
                .willAnswer(invocation -> invocation.getArgument(0));

        ProductResponse response = productService.create(new ProductCreateRequest("Keyboard", 50000, 10));

        assertThat(response.stock()).isEqualTo(10);
        assertThat(response.status()).isEqualTo(ProductStatus.ON_SALE);
    }

    @Test
    void get_notFound_throws() {
        given(productRepository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> productService.get(99L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PRODUCT_NOT_FOUND);
    }

    @Test
    void hide_changesStatusToHidden() {
        Product product = Product.create("Keyboard", 50000);
        given(productRepository.findById(1L)).willReturn(Optional.of(product));

        productService.hide(1L);

        assertThat(product.getStatus()).isEqualTo(ProductStatus.HIDDEN);
    }
}