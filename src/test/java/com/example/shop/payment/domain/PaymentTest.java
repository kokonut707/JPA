package com.example.shop.payment.domain;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

    private static void assertErrorCode(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expected);
    }

    @Test
    void approved_setsStatusAndPgTransactionId() {
        Payment payment = Payment.approved(1L, "key-1", 150000, "TX-1");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payment.getPgTxId()).isEqualTo("TX-1");
        assertThat(payment.getAmount()).isEqualTo(150000);
        assertThat(payment.getIdempotencyKey()).isEqualTo("key-1");
    }

    @Test
    void failed_hasNoPgTransactionId() {
        Payment payment = Payment.failed(1L, "key-1", 150000);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getPgTxId()).isNull();
    }

    @Test
    void create_invalidValues_throw() {
        assertErrorCode(() -> Payment.approved(1L, " ", 1000, "TX"), ErrorCode.INVALID_INPUT);
        assertErrorCode(() -> Payment.approved(1L, null, 1000, "TX"), ErrorCode.INVALID_INPUT);
        assertErrorCode(() -> Payment.approved(1L, "key", 0, "TX"), ErrorCode.INVALID_INPUT);
        assertErrorCode(() -> Payment.failed(null, "key", 1000), ErrorCode.INVALID_INPUT);
    }

    @Test
    void retryAfterFailure_approved_replacesKeyAndSetsTransactionId() {
        Payment payment = Payment.failed(1L, "key-1", 150000);

        payment.markApproved("key-2", "TX-2");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payment.getIdempotencyKey()).isEqualTo("key-2");
        assertThat(payment.getPgTxId()).isEqualTo("TX-2");
    }

    @Test
    void retryAfterFailure_failedAgain_replacesKey() {
        Payment payment = Payment.failed(1L, "key-1", 150000);

        payment.markFailed("key-2");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getIdempotencyKey()).isEqualTo("key-2");
    }

    @Test
    void retry_onApprovedPayment_throws() {
        Payment payment = Payment.approved(1L, "key-1", 150000, "TX-1");

        assertErrorCode(() -> payment.markApproved("key-2", "TX-2"), ErrorCode.INVALID_PAYMENT_STATE);
        assertErrorCode(() -> payment.markFailed("key-2"), ErrorCode.INVALID_PAYMENT_STATE);
        // 거절된 재시도는 기존 값을 바꾸지 않는다
        assertThat(payment.getIdempotencyKey()).isEqualTo("key-1");
        assertThat(payment.getPgTxId()).isEqualTo("TX-1");
    }

    @Test
    void retry_withBlankKey_throws() {
        Payment payment = Payment.failed(1L, "key-1", 150000);

        assertErrorCode(() -> payment.markApproved(" ", "TX-2"), ErrorCode.INVALID_INPUT);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void refund_approvedPayment_becomesRefunded() {
        Payment payment = Payment.approved(1L, "key-1", 150000, "TX-1");

        payment.refund();

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    void refund_failedOrAlreadyRefunded_throws() {
        Payment failed = Payment.failed(1L, "key-1", 150000);
        Payment refunded = Payment.approved(2L, "key-2", 150000, "TX-2");
        refunded.refund();

        assertErrorCode(failed::refund, ErrorCode.INVALID_PAYMENT_STATE);
        assertErrorCode(refunded::refund, ErrorCode.INVALID_PAYMENT_STATE);
    }

    // 상태 전이 조합 9가지를 모두 확인한다
    @ParameterizedTest
    @CsvSource({
            "APPROVED, APPROVED, false",
            "APPROVED, FAILED,   false",
            "APPROVED, REFUNDED, true",
            "FAILED,   APPROVED, true",
            "FAILED,   FAILED,   true",
            "FAILED,   REFUNDED, false",
            "REFUNDED, APPROVED, false",
            "REFUNDED, FAILED,   false",
            "REFUNDED, REFUNDED, false"
    })
    void canTransitionTo_coversAllCombinations(PaymentStatus from, PaymentStatus to,
                                               boolean expected) {
        assertThat(from.canTransitionTo(to)).isEqualTo(expected);
    }
}
