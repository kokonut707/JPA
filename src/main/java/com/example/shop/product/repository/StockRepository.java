package com.example.shop.product.repository;

import jakarta.persistence.LockModeType;
import com.example.shop.product.domain.Stock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StockRepository extends JpaRepository<Stock, Long> {

    // 상품 한 개의 재고 조회 (상품 상세, 수정)
    Optional<Stock> findByProductId(Long productId);

    // 여러 상품의 재고를 IN 쿼리 한 번으로 조회 (목록 조회의 N+1 방지)
    List<Stock> findByProductIdIn(Collection<Long> productIds);

    // 주문용: 재고 행을 쓰기 잠금(SELECT ... FOR UPDATE)으로 조회한다.
    // 상품 ID 오름차순으로 읽어 잠금 순서는 항상 동일하므로, 여러 상품 주문에서도 데드락이 생기지 않는다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Stock s where s.productId in :productIds order by s.productId asc")
    List<Stock> findByProductIdInForUpdate(@Param("productIds") Collection<Long> productIds);
}
