package com.example.shop.common.response;

import org.springframework.data.domain.Page;

import java.util.List;

// Page 객체를 그대로 반환하면 JSON 구조가 불안정하므로 필요한 값만 담는다
public record PageResponse<T>(List<T> content, int page, int size,
                              long totalElements, int totalPages) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}