package com.example.shop.payment.pg;

// PG 호출 결과. 성공하면 PG에서 받은 거래 ID가 들어온다
public record PgResponse(boolean success, String pgTxId) {

    public static PgResponse success(String pgTxId) {
        return new PgResponse(true, pgTxId);
    }

    public static PgResponse failure() {
        return new PgResponse(false, null);
    }
}
