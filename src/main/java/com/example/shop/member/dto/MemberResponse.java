package com.example.shop.member.dto;

import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;

public record MemberResponse(Long id, String email, String name, String phone,
                             String zipcode, String address1, String address2) {

    public static MemberResponse from(Member m) {
        Address a = m.getAddress();
        return new MemberResponse(
                m.getId(), m.getEmail(), m.getName(), m.getPhone(),
                a == null ? null : a.getZipcode(),
                a == null ? null : a.getAddress1(),
                a == null ? null : a.getAddress2());
    }
}