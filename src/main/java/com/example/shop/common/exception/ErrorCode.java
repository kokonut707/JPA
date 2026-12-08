package com.example.shop.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    INVALID_INPUT(400, "Invalid input"),
    PRODUCT_NOT_FOUND(404, "Product not found"),
    DUPLICATE_EMAIL(409, "Email already in use"),
    OUT_OF_STOCK(409, "Insufficient stock"),
    INVALID_ORDER_STATE(409, "Invalid order state transition"),
    DUPLICATE_PAYMENT(409, "Payment already processed"),
    INTERNAL_ERROR(500, "Internal server error"),
    MEMBER_NOT_FOUND(404, "Member not found"),
    CART_ITEM_NOT_FOUND(404, "Cart item not found"),
    DUPLICATE_CART_ITEM(409, "Cart item already exists, please retry"),
    PRODUCT_NOT_ON_SALE(409, "Product is not on sale"),
    ORDER_NOT_FOUND(404, "Order not found"),
    EMPTY_CART(400, "Cart is empty"),
    DELIVERY_INFO_REQUIRED(400, "Delivery information is required"),
    INVALID_PAYMENT_STATE(409, "Invalid payment state transition"),
    IDEMPOTENCY_KEY_REUSED(409, "Idempotency key was already used for another order"),
    REFUND_FAILED(502, "Refund was rejected by the payment gateway"),
    INVALID_DELIVERY_STATE(409, "Invalid delivery state transition"),
    INVALID_CREDENTIALS(401, "Invalid email or password"),
    UNAUTHORIZED(401, "Authentication is required"),
    FORBIDDEN(403, "Access is denied");

    private final int status;
    private final String message;
}
