package com.example.shop.product.repository;

import com.example.shop.product.domain.Stock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StockRepository extends JpaRepository<Stock, Long> {

    // 상품 한 개의 재고 조회 (상품 상세, 수정)
    Optional<Stock> findByProductId(Long productId);

    // 여러 상품의 재고를 IN 쿼리 한 번으로 조회 (목록 조회의 N+1 방지)
    List<Stock> findByProductIdIn(Collection<Long> productIds);

    // 재고가 충분할 때만 차감한다. 조건 확인과 차감이 SQL 한 문장이라 동시 요청에서도 원자적이다.
    // 반환값은 갱신된 행 수이고, 0이면 재고가 부족하다.
    // 벌크 UPDATE에는 JPA의 자동 시각 갱신이 적용되지 않아 updatedAt을 직접 넣는다
    @Modifying
    @Query("update Stock s set s.quantity = s.quantity - :amount, s.updatedAt = :now "
            + "where s.productId = :productId and s.quantity >= :amount")
    int decreaseIfEnough(@Param("productId") Long productId, @Param("amount") int amount,
                         @Param("now") LocalDateTime now);

    // 주문 취소 시 재고를 되돌린다. 읽고 더하고 쓰는 대신 SQL 한 문장으로 더해 갱신 유실을 막는다.
    // 반환값은 갱신된 행 수이고, 재고 행이 없으면 0 return
    @Modifying
    @Query("update Stock s set s.quantity = s.quantity + :amount, s.updatedAt = :now "
            + "where s.productId = :productId")
    int increase(@Param("productId") Long productId, @Param("amount") int amount,
                 @Param("now") LocalDateTime now);
}
