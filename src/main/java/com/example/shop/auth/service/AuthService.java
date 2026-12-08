package com.example.shop.auth.service;

import com.example.shop.auth.dto.LoginRequest;
import com.example.shop.auth.dto.TokenResponse;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Member;
import com.example.shop.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;

    public TokenResponse login(LoginRequest request) {
        // 가입할 때와 같은 규칙으로 정규화한다
        String email = request.email().trim().toLowerCase();

        // 이메일이 없는 경우, 비밀번호가 틀린 경우를 같은 오류로 응답해 가입된 이메일인지 알아내지 못하게 한다
        Member member = memberRepository.findByEmail(email)
                .filter(found -> passwordEncoder.matches(request.password(), found.getPassword()))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));

        return TokenResponse.from(jwtTokenService.issue(member));
    }
}
