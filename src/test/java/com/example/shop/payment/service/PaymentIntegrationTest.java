package com.example.shop.payment.service;

import com.example.shop.TestcontainersConfiguration;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.member.repository.MemberRepository;
import com.example.shop.order.dto.DeliveryRequest;
import com.example.shop.order.dto.OrderCreateRequest;
import com.example.shop.order.dto.OrderLineRequest;
import com.example.shop.order.service.OrderService;
import com.example.shop.payment.dto.PaymentResponse;
import com.example.shop.payment.pg.PgClient;
import com.example.shop.payment.pg.PgResponse;
import com.example.shop.product.domain.Product;
import com.example.shop.product.domain.Stock;
import com.example.shop.product.repository.ProductRepository;
import com.example.shop.product.repository.StockRepository;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

// 실제 MySQL(Testcontainers)에서 결제 멱등성을 검증한다. PG 호출 횟수는 MockPgClient를 감싼 spy로 센다.
// 스레드마다 별도 트랜잭션이 커밋되어야 하므로 테스트 메서드에 @Transactional을 붙이지 않는다.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PaymentIntegrationTest {

    @Autowired
    PaymentService paymentService;

    @Autowired
    OrderService orderService;

    @Autowired
    MemberRepository memberRepository;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    StockRepository stockRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    PgClient pgClient;

    private Long memberId;
    private String orderNumber;

    @BeforeEach
    void setUp() {
        cleanUp();
        memberId = memberRepository.save(Member.create("payment@example.com", "encoded",
                "Tester", "010-1234-5678", new Address("06236", "Seoul", "101"))).getId();
        Product product = productRepository.save(Product.create("Keyboard", 50000));
        stockRepository.save(Stock.create(product.getId(), 100));
        orderNumber = orderService.createOrder(memberId, new OrderCreateRequest(
                List.of(new OrderLineRequest(product.getId(), 3)),
                new DeliveryRequest("Receiver", "010-9999-9999", "12345", "Busan", "202")))
                .orderNumber();
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    // 외래 키 순서에 맞춰 자식 테이블부터 비운다
    private void cleanUp() {
        for (String table : List.of("payment", "delivery", "order_item", "orders",
                "cart_item", "stock", "product", "member")) {
            jdbcTemplate.execute("DELETE FROM " + table);
        }
    }

    private int paymentCount() {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM payment", Integer.class);
        return count == null ? 0 : count;
    }

    private String orderStatus() {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE order_number = ?", String.class, orderNumber);
    }

    private record Outcome(boolean finished, List<PaymentResponse> responses, int invalidOrderState,
                           int unexpected) {
    }

    // 키마다 요청을 하나씩, 스레드를 따로 만들어 모두 준비된 뒤 동시에 출발시킨다
    private Outcome payConcurrently(List<String> keys) throws InterruptedException {
        int total = keys.size();
        ExecutorService executor = Executors.newFixedThreadPool(total);
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(total);
        List<PaymentResponse> responses = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger invalidOrderState = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();

        for (String key : keys) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    responses.add(paymentService.pay(memberId, orderNumber, key));
                } catch (BusinessException e) {
                    if (e.getErrorCode() == ErrorCode.INVALID_ORDER_STATE) {
                        invalidOrderState.incrementAndGet();
                    } else {
                        unexpected.incrementAndGet();
                    }
                } catch (Exception e) {
                    unexpected.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        start.countDown();
        boolean finished = done.await(60, TimeUnit.SECONDS);
        executor.shutdown();
        return new Outcome(finished, List.copyOf(responses), invalidOrderState.get(),
                unexpected.get());
    }

    // 같은 키로 20번 동시에 요청해도 PG는 한 번만 호출되고, 모두 같은 결과를 받아야 한다
    @Test
    void concurrentPaymentsWithSameKey_callPgOnce() throws InterruptedException {
        Outcome outcome = payConcurrently(Collections.nCopies(20, "same-key"));

        long distinctPaymentIds = outcome.responses().stream()
                .map(PaymentResponse::paymentId).distinct().count();
        System.out.printf("[멱등성: 같은 키] 요청=20 -> 응답=%d, 결제 ID 종류=%d, 거절=%d, 예상 밖 실패=%d, "
                        + "결제 행=%d, 주문 상태=%s%n",
                outcome.responses().size(), distinctPaymentIds, outcome.invalidOrderState(),
                outcome.unexpected(), paymentCount(), orderStatus());

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(outcome.finished()).as("60초 안에 모든 요청이 끝났는지").isTrue();
            softly.assertThat(outcome.responses()).as("정상 응답 수").hasSize(20);
            softly.assertThat(distinctPaymentIds).as("응답에 담긴 결제 ID 종류").isEqualTo(1);
            softly.assertThat(outcome.responses()).as("모두 승인 결과")
                    .allMatch(r -> r.status().equals("APPROVED"));
            softly.assertThat(outcome.unexpected()).as("예상 밖 실패").isZero();
            softly.assertThat(paymentCount()).as("결제 행 수").isEqualTo(1);
            softly.assertThat(orderStatus()).as("주문 상태").isEqualTo("PAID");
        });
        verify(pgClient, times(1)).approve(eq(orderNumber), anyLong());
    }

    // 서로 다른 키 20개가 동시에 같은 주문을 결제하려 하면 한 건만 성공하고 PG도 한 번만 호출된다
    @Test
    void concurrentPaymentsWithDifferentKeys_payOnce() throws InterruptedException {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            keys.add("key-" + i);
        }

        Outcome outcome = payConcurrently(keys);

        System.out.printf("[멱등성: 다른 키] 요청=20 -> 성공=%d, 주문 상태 거절=%d, 예상 밖 실패=%d, "
                        + "결제 행=%d, 주문 상태=%s%n",
                outcome.responses().size(), outcome.invalidOrderState(), outcome.unexpected(),
                paymentCount(), orderStatus());

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(outcome.finished()).as("60초 안에 모든 요청이 끝났는지").isTrue();
            softly.assertThat(outcome.responses()).as("결제에 성공한 요청 수").hasSize(1);
            softly.assertThat(outcome.invalidOrderState()).as("이미 결제되어 거절된 수").isEqualTo(19);
            softly.assertThat(outcome.unexpected()).as("예상 밖 실패").isZero();
            softly.assertThat(paymentCount()).as("결제 행 수").isEqualTo(1);
            softly.assertThat(orderStatus()).as("주문 상태").isEqualTo("PAID");
        });
        verify(pgClient, times(1)).approve(eq(orderNumber), anyLong());
    }

    // 첫 시도가 PG에서 실패하면 FAILED로 남고, 같은 키 재요청은 실패를 그대로 돌려주며,
    // 새 키로 재시도하면 같은 결제 행이 승인된다
    @Test
    void failedPayment_canBeRetriedWithNewKey() {
        doReturn(PgResponse.failure()).doCallRealMethod()
                .when(pgClient).approve(anyString(), anyLong());

        PaymentResponse first = paymentService.pay(memberId, orderNumber, "key-1");
        PaymentResponse replay = paymentService.pay(memberId, orderNumber, "key-1");
        String statusAfterFailure = orderStatus();
        verify(pgClient, times(1)).approve(eq(orderNumber), anyLong());   // 재요청은 PG를 부르지 않는다
        PaymentResponse retry = paymentService.pay(memberId, orderNumber, "key-2");

        String savedKey = jdbcTemplate.queryForObject(
                "SELECT idempotency_key FROM payment", String.class);
        System.out.printf("[결제 재시도] 첫 시도=%s, 같은 키 재요청=%s, 새 키 재시도=%s, 결제 행=%d, "
                        + "저장된 키=%s, 주문 상태=%s%n",
                first.status(), replay.status(), retry.status(), paymentCount(), savedKey,
                orderStatus());

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(first.status()).as("첫 시도").isEqualTo("FAILED");
            softly.assertThat(replay.status()).as("같은 키 재요청").isEqualTo("FAILED");
            softly.assertThat(replay.paymentId()).as("같은 결제").isEqualTo(first.paymentId());
            softly.assertThat(statusAfterFailure).as("실패 직후 주문 상태").isEqualTo("PENDING");
            softly.assertThat(retry.status()).as("새 키 재시도").isEqualTo("APPROVED");
            softly.assertThat(retry.paymentId()).as("같은 결제 행 재사용").isEqualTo(first.paymentId());
            softly.assertThat(paymentCount()).as("결제 행 수").isEqualTo(1);
            softly.assertThat(savedKey).as("저장된 키").isEqualTo("key-2");
            softly.assertThat(orderStatus()).as("재시도 후 주문 상태").isEqualTo("PAID");
        });
        verify(pgClient, times(2)).approve(eq(orderNumber), anyLong());
    }
}
