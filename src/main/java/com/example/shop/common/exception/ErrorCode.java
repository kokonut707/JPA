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
    INTERNAL_ERROR(500, "Internal server error");

    private final int status;
    private final String message;
}