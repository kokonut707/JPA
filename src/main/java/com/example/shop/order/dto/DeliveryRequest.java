package com.example.shop.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeliveryRequest(
        @NotBlank @Size(max = 100) String receiverName,
        @NotBlank @Size(max = 20) String receiverPhone,
        @NotBlank @Size(max = 10) String zipcode,
        @NotBlank @Size(max = 255) String address1,
        @Size(max = 255) String address2) {
}