package com.example.shop.auth.service;

import com.example.shop.auth.config.JwtProperties;
import com.example.shop.member.domain.Member;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

// 액세스 토큰만 발급한다. 토큰에는 회원 ID(sub)와 권한(role)만 담고, 개인정보는 넣지 않는다
@Service
@RequiredArgsConstructor
public class JwtTokenService {

    public static final String ROLE_CLAIM = "role";
    private static final String ISSUER = "shop";

    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;
    private final Clock clock;

    public IssuedToken issue(Member member) {
        Duration lifetime = Duration.ofMinutes(properties.expirationMinutes());
        Instant now = clock.instant();

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(String.valueOf(member.getId()))
                .issuedAt(now)
                .expiresAt(now.plus(lifetime))
                .claim(ROLE_CLAIM, member.getRole().name())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();

        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(token, lifetime.toSeconds());
    }

    public record IssuedToken(String value, long expiresInSeconds) {
    }
}
