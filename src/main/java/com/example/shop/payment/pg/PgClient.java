package com.example.shop.payment.pg;

// 외부 PG 연동을 감춘 인터페이스. 지금은 MockPgClient가 구현하고, 실제 PG를 붙일 때 구현체만 바꾼다
public interface PgClient {

    // 결제 승인 요청
    PgResponse approve(String orderNumber, long amount);

    // 승인된 거래를 환불
    PgResponse refund(String pgTxId, long amount);
}
