package com.example.shop.member.repository;

import com.example.shop.member.domain.Member;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {

    // select ... where email = ?
    boolean existsByEmail(String email);

    // 로그인용: 이메일은 가입할 때 소문자로 저장되므로 소문자로 조회한다
    Optional<Member> findByEmail(String email);
}