package com.example.shop.order.dto;

import com.example.shop.order.domain.Delivery;

public record DeliveryResponse(String receiverName, String receiverPhone, String zipcode,
                               String address1, String address2, String status) {

    public static DeliveryResponse from(Delivery delivery) {
        return new DeliveryResponse(delivery.getReceiverName(), delivery.getReceiverPhone(),
                delivery.getZipcode(), delivery.getAddress1(), delivery.getAddress2(),
                delivery.getStatus().name());
    }
}