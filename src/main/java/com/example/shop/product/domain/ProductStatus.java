package com.example.shop.product.domain;

public enum ProductStatus {
    ON_SALE,   // 판매중
    HIDDEN     // 숨김 (삭제 대신 사용, 주문 이력 보존)
    // 품절은 상태로 저장하지 않고 재고 수량(stock.quantity == 0)으로 판단한다
}