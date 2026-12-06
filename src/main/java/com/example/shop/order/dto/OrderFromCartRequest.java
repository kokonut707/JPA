package com.example.shop.order.dto;

import jakarta.validation.Valid;

public record OrderFromCartRequest(@Valid DeliveryRequest delivery) {
}