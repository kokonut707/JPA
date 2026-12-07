package com.example.shop.auth.service;

import com.example.shop.auth.config.JwtConfig;
import com.example.shop.auth.config.JwtProperties;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.member.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 스프링 컨텍스트 없이 실제 Nimbus 인코더·디코더로 토큰의 발급과 검증을 확인한다
class JwtTokenServiceTest {

    private static final String SECRET = "unit-test-secret-key-0123456789-abcdefghij";
    private static final String OTHER_SECRET = "another-secret-key-0123456789-abcdefghijkl";

    private final JwtConfig config = new JwtConfig();

    private JwtTokenService service(String secret, Clock clock) {
        JwtProperties properties = new JwtProperties(secret, 60);
        SecretKey key = config.jwtSecretKey(properties);
        JwtEncoder encoder = config.jwtEncoder(key);
        return new JwtTokenService(encoder, properties, clock);
    }

    private JwtDecoder decoder(String secret) {
        return config.jwtDecoder(config.jwtSecretKey(new JwtProperties(secret, 60)));
    }

    private Member member(long id, Role role) {
        Member member = Member.create("a@example.com", "encoded", "Tester", "010-1234-5678",
                new Address("06236", "Seoul", "101"));
        ReflectionTestUtils.setField(member, "id", id);
        ReflectionTestUtils.setField(member, "role", role);
        return member;
    }

    @Test
    void issue_createsTokenWithMemberIdRoleAndOneHourExpiry() {
        JwtTokenService service = service(SECRET, Clock.systemUTC());

        JwtTokenService.IssuedToken issued = service.issue(member(7L, Role.ADMIN));
        Jwt jwt = decoder(SECRET).decode(issued.value());

        assertThat(jwt.getSubject()).isEqualTo("7");
        assertThat(jwt.getClaimAsString(JwtTokenService.ROLE_CLAIM)).isEqualTo("ADMIN");
        // iss는 URL이 아닌 문자열("shop")이라 getIssuer()(URL 변환) 대신 문자열로 읽는다
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("shop");
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofHours(1));
        assertThat(issued.expiresInSeconds()).isEqualTo(3600);
    }

    @Test
    void issue_doesNotPutPersonalDataInTheToken() {
        JwtTokenService service = service(SECRET, Clock.systemUTC());

        Jwt jwt = decoder(SECRET).decode(service.issue(member(7L, Role.USER)).value());

        assertThat(jwt.getClaims()).doesNotContainKeys("email", "name", "phone", "password");
    }

    @Test
    void decode_expiredToken_isRejected() {
        // 2시간 전에 발급한 토큰은 만료 시간(1시간)이 이미 지났다
        Clock twoHoursAgo = Clock.fixed(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC);
        String token = service(SECRET, twoHoursAgo).issue(member(7L, Role.USER)).value();

        assertThatThrownBy(() -> decoder(SECRET).decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_tokenSignedWithAnotherSecret_isRejected() {
        String token = service(OTHER_SECRET, Clock.systemUTC()).issue(member(7L, Role.USER)).value();

        assertThatThrownBy(() -> decoder(SECRET).decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_tamperedPayload_isRejected() {
        String token = service(SECRET, Clock.systemUTC()).issue(member(7L, Role.USER)).value();
        String[] parts = token.split("\\.");
        // 서명은 그대로고 본문(payload)만 바뀌면 서명 검증에서 걸러져야 한다
        String tampered = parts[0] + "." + parts[1].substring(0, parts[1].length() - 2) + "AA." + parts[2];

        assertThatThrownBy(() -> decoder(SECRET).decode(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_garbage_isRejected() {
        assertThatThrownBy(() -> decoder(SECRET).decode("not-a-token")).isInstanceOf(JwtException.class);
    }

    @Test
    void secretKey_shorterThan32Bytes_failsAtStartup() {
        assertThatThrownBy(() -> config.jwtSecretKey(new JwtProperties("too-short", 60)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> config.jwtSecretKey(new JwtProperties(null, 60)))
                .isInstanceOf(IllegalStateException.class);
    }
}
