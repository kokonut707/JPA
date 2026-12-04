package com.example.shop.cart.service;

import com.example.shop.cart.domain.CartItem;
import com.example.shop.cart.dto.CartAddRequest;
import com.example.shop.cart.dto.CartItemResponse;
import com.example.shop.cart.dto.CartResponse;
import com.example.shop.cart.dto.CartUpdateRequest;
import com.example.shop.cart.repository.CartItemRepository;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.repository.MemberRepository;
import com.example.shop.product.domain.Product;
import com.example.shop.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CartService {

    private final CartItemRepository cartItemRepository;
    private final ProductRepository productRepository;
    private final MemberRepository memberRepository;

    @Transactional
    public CartResponse addItem(Long memberId, CartAddRequest req) {
        validateMember(memberId);

        Product product = productRepository.findById(req.productId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_NOT_FOUND));
        if (!product.isOrderable()) {
            throw new BusinessException(ErrorCode.PRODUCT_NOT_ON_SALE);
        }

        CartItem existing = cartItemRepository
                .findByMemberIdAndProductId(memberId, product.getId())
                .orElse(null);

        if (existing != null) { // 이미 동일 상품이 담겨있으면 수량만 UPDATE
            existing.addQuantity(req.quantity());
        } else {
            try {
                cartItemRepository.saveAndFlush(
                        CartItem.create(memberId, product.getId(), req.quantity()));
            } catch (DataIntegrityViolationException e) {
                // 같은 상품을 동시에 담으면 (member_id, product_id) UNIQUE 제약이 막는다
                throw new BusinessException(ErrorCode.DUPLICATE_CART_ITEM);
            }
        }
        return getCart(memberId);
    }

    public CartResponse getCart(Long memberId) {
        List<CartItem> items = cartItemRepository.findByMemberIdOrderByIdAsc(memberId);

        // 상품은 한 번의 쿼리로 가져와 N+1을 피한다
        List<Long> productIds = items.stream().map(CartItem::getProductId).toList();
        Map<Long, Product> products = productIds.isEmpty()
                ? Map.of()
                : productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        List<CartItemResponse> responses = items.stream()
                .filter(item -> products.containsKey(item.getProductId()))
                .map(item -> {
                    Product p = products.get(item.getProductId());
                    return new CartItemResponse(item.getId(), p.getId(), p.getName(),
                            // 가격을 고정하지 않고 주문 생성 시점에 가격 스냅샷을 order_item에 저장한다
                            p.getPrice(), item.getQuantity(),
                            p.getPrice() * item.getQuantity(), p.isOrderable());
                })
                .toList();

        long total = responses.stream()
                .filter(CartItemResponse::orderable)
                .mapToLong(CartItemResponse::lineAmount)
                .sum();
        return new CartResponse(responses, total);
    }

    @Transactional
    public CartResponse updateQuantity(Long memberId, Long itemId, CartUpdateRequest req) {
        CartItem item = findOwnItem(memberId, itemId);
        item.changeQuantity(req.quantity());
        return getCart(memberId);
    }

    @Transactional
    public void removeItem(Long memberId, Long itemId) {
        cartItemRepository.delete(findOwnItem(memberId, itemId));
    }

    private CartItem findOwnItem(Long memberId, Long itemId) {
        return cartItemRepository.findByIdAndMemberId(itemId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CART_ITEM_NOT_FOUND));
    }

    private void validateMember(Long memberId) {
        if (!memberRepository.existsById(memberId)) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
    }
}