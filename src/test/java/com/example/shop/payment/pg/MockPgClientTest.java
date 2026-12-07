package com.example.shop.payment.pg;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MockPgClientTest {

    private final MockPgClient pgClient = new MockPgClient();

    @Test
    void approve_succeedsWithNewTransactionIdEachTime() {
        PgResponse first = pgClient.approve("202612070000001", 150000);
        PgResponse second = pgClient.approve("202612070000001", 150000);

        assertThat(first.success()).isTrue();
        assertThat(first.pgTxId()).startsWith("MOCK-");
        assertThat(second.pgTxId()).isNotEqualTo(first.pgTxId());
    }

    @Test
    void refund_succeedsWithSameTransactionId() {
        PgResponse response = pgClient.refund("MOCK-123", 150000);

        assertThat(response.success()).isTrue();
        assertThat(response.pgTxId()).isEqualTo("MOCK-123");
    }
}
