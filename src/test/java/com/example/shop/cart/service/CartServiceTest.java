package com.example.shop.cart.service;

import com.example.shop.cart.domain.CartItem;
import com.example.shop.cart.dto.CartAddRequest;
import com.example.shop.cart.dto.CartResponse;
import com.example.shop.cart.dto.CartUpdateRequest;
import com.example.shop.cart.repository.CartItemRepository;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.repository.MemberRepository;
import com.example.shop.product.domain.Product;
import com.example.shop.product.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    @Mock
    CartItemRepository cartItemRepository;

    @Mock
    ProductRepository productRepository;

    @Mock
    MemberRepository memberRepository;

    @InjectMocks
    CartService cartService;

    private Product product(Long id) {
        Product product = Product.create("Keyboard", 50000);
        ReflectionTestUtils.setField(product, "id", id);
        return product;
    }

    @Test
    void addItem_newProduct_createsCartItem() {
        Product product = product(10L);
        CartItem saved = CartItem.create(1L, 10L, 2);
        given(memberRepository.existsById(1L)).willReturn(true);
        given(productRepository.findById(10L)).willReturn(Optional.of(product));
        given(cartItemRepository.findByMemberIdAndProductId(1L, 10L)).willReturn(Optional.empty());
        given(cartItemRepository.saveAndFlush(any(CartItem.class))).willAnswer(i -> i.getArgument(0));
        given(cartItemRepository.findByMemberIdOrderByIdAsc(1L)).willReturn(List.of(saved));
        given(productRepository.findAllById(any())).willReturn(List.of(product));

        CartResponse response = cartService.addItem(1L, new CartAddRequest(10L, 2));

        verify(cartItemRepository).saveAndFlush(any(CartItem.class));
        assertThat(response.items()).hasSize(1);
        assertThat(response.totalAmount()).isEqualTo(100000);
    }

    @Test
    void addItem_sameProduct_mergesQuantity() {
        Product product = product(10L);
        CartItem existing = CartItem.create(1L, 10L, 2);
        given(memberRepository.existsById(1L)).willReturn(true);
        given(productRepository.findById(10L)).willReturn(Optional.of(product));
        given(cartItemRepository.findByMemberIdAndProductId(1L, 10L)).willReturn(Optional.of(existing));
        given(cartItemRepository.findByMemberIdOrderByIdAsc(1L)).willReturn(List.of(existing));
        given(productRepository.findAllById(any())).willReturn(List.of(product));

        cartService.addItem(1L, new CartAddRequest(10L, 3));

        assertThat(existing.getQuantity()).isEqualTo(5);
    }

    @Test
    void addItem_exceedsMaxQuantity_throws() {
        Product product = product(10L);
        CartItem existing = CartItem.create(1L, 10L, 990);
        given(memberRepository.existsById(1L)).willReturn(true);
        given(productRepository.findById(10L)).willReturn(Optional.of(product));
        given(cartItemRepository.findByMemberIdAndProductId(1L, 10L)).willReturn(Optional.of(existing));

        assertThatThrownBy(() -> cartService.addItem(1L, new CartAddRequest(10L, 20)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT);
    }

    @Test
    void addItem_hiddenProduct_throws() {
        Product product = product(10L);
        product.hide();
        given(memberRepository.existsById(1L)).willReturn(true);
        given(productRepository.findById(10L)).willReturn(Optional.of(product));

        assertThatThrownBy(() -> cartService.addItem(1L, new CartAddRequest(10L, 1)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PRODUCT_NOT_ON_SALE);
    }

    @Test
    void updateQuantity_otherMembersItem_throwsNotFound() {
        given(cartItemRepository.findByIdAndMemberId(5L, 2L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> cartService.updateQuantity(2L, 5L, new CartUpdateRequest(3)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.CART_ITEM_NOT_FOUND);
    }
}