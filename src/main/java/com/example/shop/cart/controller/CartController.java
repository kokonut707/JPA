package com.example.shop.cart.controller;

import com.example.shop.cart.dto.CartAddRequest;
import com.example.shop.cart.dto.CartResponse;
import com.example.shop.cart.dto.CartUpdateRequest;
import com.example.shop.cart.service.CartService;
import com.example.shop.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cart")
@RequiredArgsConstructor
public class CartController {

    private final CartService cartService;

    // TODO: X-Member-Id 헤더는 개발용 임시 방식이다. 6일차에 JWT 인증 정보로 교체한다
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CartResponse> addItem(@RequestHeader("X-Member-Id") Long memberId,
                                             @Valid @RequestBody CartAddRequest request) {
        return ApiResponse.ok(cartService.addItem(memberId, request));
    }

    @GetMapping
    public ApiResponse<CartResponse> getCart(@RequestHeader("X-Member-Id") Long memberId) {
        return ApiResponse.ok(cartService.getCart(memberId));
    }

    @PatchMapping("/{itemId}")
    public ApiResponse<CartResponse> updateQuantity(@RequestHeader("X-Member-Id") Long memberId,
                                                    @PathVariable Long itemId,
                                                    @Valid @RequestBody CartUpdateRequest request) {
        return ApiResponse.ok(cartService.updateQuantity(memberId, itemId, request));
    }

    @DeleteMapping("/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeItem(@RequestHeader("X-Member-Id") Long memberId,
                           @PathVariable Long itemId) {
        cartService.removeItem(memberId, itemId);
    }
}