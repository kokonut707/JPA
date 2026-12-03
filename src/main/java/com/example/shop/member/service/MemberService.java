package com.example.shop.member.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.member.dto.MemberResponse;
import com.example.shop.member.dto.SignupRequest;
import com.example.shop.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public MemberResponse signup(SignupRequest req) {
        String email = req.email().trim().toLowerCase(); // 소문자로 정규화

        if (memberRepository.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }

        boolean hasAddress = req.zipcode() != null || req.address1() != null || req.address2() != null;
        Address address = hasAddress
                ? new Address(req.zipcode(), req.address1(), req.address2())
                : null;

        Member member = Member.create(email, passwordEncoder.encode(req.password()),
                req.name(), req.phone(), address);

        try {
            memberRepository.saveAndFlush(member);
        } catch (DataIntegrityViolationException e) {
            // 동시 가입 요청이 existsByEmail을 모두 통과해도 DB의 UNIQUE 제약이 막는다
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        return MemberResponse.from(member);
    }
}