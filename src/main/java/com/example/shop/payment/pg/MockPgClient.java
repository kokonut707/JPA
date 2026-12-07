package com.example.shop.payment.pg;

import org.springframework.stereotype.Component;

import java.util.UUID;

// 개발/테스트용 모의 PG. 승인과 환불 항상 성공
// 실패 시나리오는 테스트에서 PgClient를 실패하도록 만든 구현으로 확인한다
@Component
public class MockPgClient implements PgClient {

    @Override
    public PgResponse approve(String orderNumber, long amount) {
        return PgResponse.success("MOCK-" + UUID.randomUUID());
    }

    @Override
    public PgResponse refund(String pgTxId, long amount) {
        return PgResponse.success(pgTxId);
    }
}
