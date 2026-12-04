package com.example.shop.product.repository;

import com.example.shop.product.domain.Stock;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StockRepository extends JpaRepository<Stock, Long> {

    // 상품 한 개의 재고 조회 (상품 상세, 수정)
    Optional<Stock> findByProductId(Long productId);

    // 여러 상품의 재고를 IN 쿼리 한 번으로 조회 (목록 조회의 N+1 방지)
    List<Stock> findByProductIdIn(Collection<Long> productIds);
}