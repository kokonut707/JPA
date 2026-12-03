package com.example.shop.member.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SignupRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(min = 8, max = 64) String password,
        @NotBlank @Size(max = 100) String name,
        @Size(max = 20) String phone,
        @Size(max = 10) String zipcode,
        @Size(max = 255) String address1,
        @Size(max = 255) String address2) {
}