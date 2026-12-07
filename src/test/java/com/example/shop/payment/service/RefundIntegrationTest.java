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

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

// 결제 완료 주문의 취소가 실제 MySQL(Testcontainers)에서 환불, 상태 변경, 재고 복원을 함께 처리하는지 검증한다.
// 스레드마다 별도 트랜잭션이 커밋되어야 하므로 테스트 메서드에 @Transactional을 붙이지 않는다.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RefundIntegrationTest {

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
    private Long productId;
    private String orderNumber;

    // 재고 100개 중 3개를 주문하고 결제까지 끝낸 상태(재고 97, 주문 PAID, 결제 APPROVED)에서 시작한다
    @BeforeEach
    void setUp() {
        cleanUp();
        memberId = memberRepository.save(Member.create("refund@example.com", "encoded",
                "Tester", "010-1234-5678", new Address("06236", "Seoul", "101"))).getId();
        Product product = productRepository.save(Product.create("Keyboard", 50000));
        productId = product.getId();
        stockRepository.save(Stock.create(productId, 100));
        orderNumber = orderService.createOrder(memberId, new OrderCreateRequest(
                List.of(new OrderLineRequest(productId, 3)),
                new DeliveryRequest("Receiver", "010-9999-9999", "12345", "Busan", "202")))
                .orderNumber();
        paymentService.pay(memberId, orderNumber, "pay-key");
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

    private int stockOf() {
        return stockRepository.findByProductId(productId).orElseThrow().getQuantity();
    }

    private String orderStatus() {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE order_number = ?", String.class, orderNumber);
    }

    private String paymentStatus() {
        return jdbcTemplate.queryForObject("SELECT status FROM payment", String.class);
    }

    @Test
    void cancelPaidOrder_refundsAndRestoresStock() {
        int stockBefore = stockOf();

        orderService.cancelOrder(memberId, orderNumber);

        System.out.printf("[환불] 취소 전 재고=%d -> 주문=%s, 결제=%s, 재고=%d%n",
                stockBefore, orderStatus(), paymentStatus(), stockOf());
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(stockBefore).as("취소 전 재고").isEqualTo(97);
            softly.assertThat(orderStatus()).as("주문 상태").isEqualTo("CANCELED");
            softly.assertThat(paymentStatus()).as("결제 상태").isEqualTo("REFUNDED");
            softly.assertThat(stockOf()).as("복원된 재고").isEqualTo(100);
        });
        verify(pgClient, times(1)).refund(anyString(), eq(150000L));
    }

    // PG가 환불을 거절하면 상태 변경과 재고 복원이 모두 롤백되어야 한다
    @Test
    void refundRejected_rollsBackOrderAndStock() {
        doReturn(PgResponse.failure()).when(pgClient).refund(anyString(), anyLong());

        assertThatThrownBy(() -> orderService.cancelOrder(memberId, orderNumber))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.REFUND_FAILED);

        System.out.printf("[환불 거절] 주문=%s, 결제=%s, 재고=%d%n",
                orderStatus(), paymentStatus(), stockOf());
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(orderStatus()).as("주문 상태(롤백)").isEqualTo("PAID");
            softly.assertThat(paymentStatus()).as("결제 상태(롤백)").isEqualTo("APPROVED");
            softly.assertThat(stockOf()).as("재고(롤백)").isEqualTo(97);
        });
    }

    // 결제 완료 주문을 20개 요청이 동시에 취소해도 환불은 한 번, 재고 복원도 한 번만 일어나야 한다
    @Test
    void concurrentCancelsOfPaidOrder_refundOnce() throws InterruptedException {
        int total = 20;
        ExecutorService executor = Executors.newFixedThreadPool(total);
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(total);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger invalidState = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();

        for (String ignored : Collections.nCopies(total, orderNumber)) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    orderService.cancelOrder(memberId, orderNumber);
                    success.incrementAndGet();
                } catch (BusinessException e) {
                    if (e.getErrorCode() == ErrorCode.INVALID_ORDER_STATE) {
                        invalidState.incrementAndGet();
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

        System.out.printf("[환불 동시성] 요청=20 -> 성공=%d, 상태 거절=%d, 예상 밖 실패=%d, 주문=%s, 결제=%s, "
                        + "재고=%d%n",
                success.get(), invalidState.get(), unexpected.get(), orderStatus(),
                paymentStatus(), stockOf());
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(finished).as("60초 안에 모든 요청이 끝났는지").isTrue();
            softly.assertThat(success.get()).as("취소에 성공한 수").isEqualTo(1);
            softly.assertThat(invalidState.get()).as("이미 취소되어 거절된 수").isEqualTo(19);
            softly.assertThat(unexpected.get()).as("예상 밖 실패").isZero();
            softly.assertThat(orderStatus()).as("주문 상태").isEqualTo("CANCELED");
            softly.assertThat(paymentStatus()).as("결제 상태").isEqualTo("REFUNDED");
            softly.assertThat(stockOf()).as("재고(한 번만 복원)").isEqualTo(100);
        });
        verify(pgClient, times(1)).refund(anyString(), anyLong());
    }

    @Test
    void cancelPendingOrder_doesNotCallRefund() {
        // 결제 전 주문은 환불 없이 취소된다. 새 주문을 하나 더 만들어 확인한다
        String pendingNumber = orderService.createOrder(memberId, new OrderCreateRequest(
                List.of(new OrderLineRequest(productId, 2)),
                new DeliveryRequest("Receiver", "010-9999-9999", "12345", "Busan", "202")))
                .orderNumber();
        int stockBefore = stockOf();

        orderService.cancelOrder(memberId, pendingNumber);

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(stockBefore).as("취소 전 재고").isEqualTo(95);
            softly.assertThat(stockOf()).as("복원된 재고").isEqualTo(97);
        });
        verify(pgClient, never()).refund(anyString(), anyLong());
    }
}
