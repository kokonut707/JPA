package com.example.shop.cart.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record CartUpdateRequest(@Min(1) @Max(999) int quantity) {
}