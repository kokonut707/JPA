package com.example.shop.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

// application.yml의 app.jwt 설정. 비밀 키는 환경 변수로 덮어쓰고, 저장소에는 개발용 값만 둔다
@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(String secret, long expirationMinutes) {
}
