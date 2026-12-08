package com.example.shop.auth.service;

import com.example.shop.auth.dto.LoginRequest;
import com.example.shop.auth.dto.TokenResponse;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    MemberRepository memberRepository;

    @Mock
    PasswordEncoder passwordEncoder;

    @Mock
    JwtTokenService jwtTokenService;

    @InjectMocks
    AuthService authService;

    private Member member() {
        return Member.create("a@example.com", "encoded", "Tester", "010-1234-5678",
                new Address("06236", "Seoul", "101"));
    }

    private static void assertInvalidCredentials(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_CREDENTIALS);
    }

    @Test
    void login_validCredentials_returnsBearerToken() {
        Member member = member();
        given(memberRepository.findByEmail("a@example.com")).willReturn(Optional.of(member));
        given(passwordEncoder.matches("password123", "encoded")).willReturn(true);
        given(jwtTokenService.issue(member))
                .willReturn(new JwtTokenService.IssuedToken("token-value", 3600));

        TokenResponse response = authService.login(new LoginRequest("a@example.com", "password123"));

        assertThat(response.accessToken()).isEqualTo("token-value");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(3600);
    }

    @Test
    void login_normalizesEmail() {
        // 가입할 때처럼 앞뒤 공백을 지우고 소문자로 바꿔서 조회한다
        Member member = member();
        given(memberRepository.findByEmail("a@example.com")).willReturn(Optional.of(member));
        given(passwordEncoder.matches("password123", "encoded")).willReturn(true);
        given(jwtTokenService.issue(member))
                .willReturn(new JwtTokenService.IssuedToken("token-value", 3600));

        authService.login(new LoginRequest("  A@Example.COM ", "password123"));

        verify(memberRepository).findByEmail("a@example.com");
    }

    @Test
    void login_unknownEmail_throwsInvalidCredentials() {
        given(memberRepository.findByEmail("nobody@example.com")).willReturn(Optional.empty());

        assertInvalidCredentials(() ->
                authService.login(new LoginRequest("nobody@example.com", "password123")));
        verify(jwtTokenService, never()).issue(any());
    }

    @Test
    void login_wrongPassword_throwsSameErrorAsUnknownEmail() {
        // 이메일이 없는 경우와 같은 오류 코드라서, 가입된 이메일인지 구분할 수 없다
        given(memberRepository.findByEmail("a@example.com")).willReturn(Optional.of(member()));
        given(passwordEncoder.matches("wrong-password", "encoded")).willReturn(false);

        assertInvalidCredentials(() ->
                authService.login(new LoginRequest("a@example.com", "wrong-password")));
        verify(jwtTokenService, never()).issue(any());
    }
}
