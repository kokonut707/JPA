package com.example.shop.auth.dto;

import com.example.shop.auth.service.JwtTokenService.IssuedToken;

// expiresIn은 초 단위. 요청 헤더는 "Authorization: Bearer <accessToken>"으로 보낸다
public record TokenResponse(String accessToken, String tokenType, long expiresIn) {

    public static TokenResponse from(IssuedToken token) {
        return new TokenResponse(token.value(), "Bearer", token.expiresInSeconds());
    }
}
