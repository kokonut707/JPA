package com.example.shop.member.repository;

import com.example.shop.member.domain.Member;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, Long> {

    // select ... where email = ?
    boolean existsByEmail(String email);
}