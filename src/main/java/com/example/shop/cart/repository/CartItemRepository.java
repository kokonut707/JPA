package com.example.shop.cart.repository;

import com.example.shop.cart.domain.CartItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {

    Optional<CartItem> findByMemberIdAndProductId(Long memberId, Long productId);

    // 회원 본인의 장바구니 항목만 조회한다
    Optional<CartItem> findByIdAndMemberId(Long id, Long memberId);

    List<CartItem> findByMemberIdOrderByIdAsc(Long memberId);
}