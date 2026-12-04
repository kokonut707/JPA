package com.example.shop.member.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Member;
import com.example.shop.member.dto.MemberResponse;
import com.example.shop.member.dto.SignupRequest;
import com.example.shop.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class MemberServiceTest {

    @Mock
    MemberRepository memberRepository;

    @Mock
    PasswordEncoder passwordEncoder;

    @InjectMocks
    MemberService memberService;

    private SignupRequest request(String email) {
        return new SignupRequest(email, "password123!", "Tester", null, null, null, null);
    }

    @Test
    void signup_success_encodesPasswordAndLowercasesEmail() {
        given(memberRepository.existsByEmail("user@example.com")).willReturn(false);
        given(passwordEncoder.encode("password123!")).willReturn("encoded");
        given(memberRepository.saveAndFlush(any(Member.class)))
                .willAnswer(invocation -> invocation.getArgument(0));

        MemberResponse response = memberService.signup(request("User@Example.com"));

        assertThat(response.email()).isEqualTo("user@example.com");
        verify(passwordEncoder).encode("password123!");
    }

    @Test
    void signup_duplicateEmail_throws() {
        given(memberRepository.existsByEmail("user@example.com")).willReturn(true);

        assertThatThrownBy(() -> memberService.signup(request("user@example.com")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.DUPLICATE_EMAIL);
    }

    @Test
    void signup_uniqueConstraintViolation_throwsDuplicateEmail() {
        given(memberRepository.existsByEmail(any())).willReturn(false);
        given(passwordEncoder.encode(any())).willReturn("encoded");
        given(memberRepository.saveAndFlush(any(Member.class)))
                .willThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> memberService.signup(request("user@example.com")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.DUPLICATE_EMAIL);
    }
}