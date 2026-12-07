package com.example.shop.order.service;

import com.example.shop.TestcontainersConfiguration;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.member.repository.MemberRepository;
import com.example.shop.order.dto.DeliveryRequest;
import com.example.shop.order.dto.OrderCreateRequest;
import com.example.shop.order.dto.OrderLineRequest;
import com.example.shop.payment.pg.PgClient;
import com.example.shop.payment.service.PaymentService;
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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

// 출고, 배송 완료와 취소가 실제 MySQL(Testcontainers)에서 주문·배송·결제·재고를 일관되게 바꾸는지 검증한다.
// 스레드마다 별도 트랜잭션이 커밋되어야 하므로 테스트 메서드에 @Transactional을 붙이지 않는다.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class FulfillmentIntegrationTest {

    @Autowired
    OrderService orderService;

    @Autowired
    OrderFulfillmentService fulfillmentService;

    @Autowired
    PaymentService paymentService;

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

    // 재고 100개 중 3개를 주문하고 결제까지 끝낸 상태(재고 97, 주문 PAID, 배송 READY)에서 시작한다
    @BeforeEach
    void setUp() {
        cleanUp();
        memberId = memberRepository.save(Member.create("fulfillment@example.com", "encoded",
                "Tester", "010-1234-5678", new Address("06236", "Seoul", "101"))).getId();
        Product product = productRepository.save(Product.create("Keyboard", 50000));
        productId = product.getId();
        stockRepository.save(Stock.create(productId, 100));
        orderNumber = placeOrder(3);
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

    private String placeOrder(int quantity) {
        return orderService.createOrder(memberId, new OrderCreateRequest(
                List.of(new OrderLineRequest(productId, quantity)),
                new DeliveryRequest("Receiver", "010-9999-9999", "12345", "Busan", "202")))
                .orderNumber();
    }

    private int stockOf() {
        return stockRepository.findByProductId(productId).orElseThrow().getQuantity();
    }

    private String orderStatus(String number) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE order_number = ?", String.class, number);
    }

    private String deliveryStatus(String number) {
        return jdbcTemplate.queryForObject(
                "SELECT d.status FROM delivery d JOIN orders o ON o.id = d.order_id "
                        + "WHERE o.order_number = ?", String.class, number);
    }

    private String paymentStatus() {
        return jdbcTemplate.queryForObject("SELECT status FROM payment", String.class);
    }

    private static void assertErrorCode(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expected);
    }

    @Test
    void shipThenDeliver_updatesOrderAndDeliveryTogether() {
        fulfillmentService.ship(orderNumber);
        String orderAfterShip = orderStatus(orderNumber);
        String deliveryAfterShip = deliveryStatus(orderNumber);

        fulfillmentService.deliver(orderNumber);

        System.out.printf("[출고] 주문=%s, 배송=%s -> [배송 완료] 주문=%s, 배송=%s%n",
                orderAfterShip, deliveryAfterShip, orderStatus(orderNumber),
                deliveryStatus(orderNumber));
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(orderAfterShip).as("출고 후 주문").isEqualTo("SHIPPED");
            softly.assertThat(deliveryAfterShip).as("출고 후 배송").isEqualTo("SHIPPING");
            softly.assertThat(orderStatus(orderNumber)).as("배송 완료 후 주문").isEqualTo("DELIVERED");
            softly.assertThat(deliveryStatus(orderNumber)).as("배송 완료 후 배송").isEqualTo("DELIVERED");
        });
    }

    @Test
    void cancelAfterShipping_isRejectedAndNothingChanges() {
        fulfillmentService.ship(orderNumber);

        assertErrorCode(() -> orderService.cancelOrder(memberId, orderNumber),
                ErrorCode.INVALID_ORDER_STATE);

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(orderStatus(orderNumber)).as("주문 상태").isEqualTo("SHIPPED");
            softly.assertThat(paymentStatus()).as("결제 상태").isEqualTo("APPROVED");
            softly.assertThat(stockOf()).as("재고(복원되지 않음)").isEqualTo(97);
        });
        verify(pgClient, never()).refund(anyString(), anyLong());
    }

    @Test
    void shipUnpaidOrder_isRejected() {
        String pendingNumber = placeOrder(2);

        assertErrorCode(() -> fulfillmentService.ship(pendingNumber), ErrorCode.INVALID_ORDER_STATE);

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(orderStatus(pendingNumber)).as("주문 상태").isEqualTo("PENDING");
            softly.assertThat(deliveryStatus(pendingNumber)).as("배송 상태").isEqualTo("READY");
        });
    }

    // 같은 결제 완료 주문에 출고 10건과 취소 10건이 동시에 오면, 하나만 성공하고 나머지는 모두 거절되어야 한다.
    // 어느 쪽이 이기든 주문, 배송, 결제, 재고가 서로 어긋나지 않아야 한다
    @Test
    void concurrentShipAndCancel_stayConsistent() throws InterruptedException {
        AtomicInteger shipSuccess = new AtomicInteger();
        AtomicInteger shipRejected = new AtomicInteger();
        AtomicInteger cancelSuccess = new AtomicInteger();
        AtomicInteger cancelRejected = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();

        List<Runnable> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> attempt(shipSuccess, shipRejected, unexpected,
                    () -> fulfillmentService.ship(orderNumber)));
            tasks.add(() -> attempt(cancelSuccess, cancelRejected, unexpected,
                    () -> orderService.cancelOrder(memberId, orderNumber)));
        }
        boolean finished = runConcurrently(tasks);

        String order = orderStatus(orderNumber);
        String delivery = deliveryStatus(orderNumber);
        String payment = paymentStatus();
        int stock = stockOf();
        System.out.printf("[출고 vs 취소] 출고 성공=%d 거절=%d, 취소 성공=%d 거절=%d, 예상 밖 실패=%d -> "
                        + "주문=%s, 배송=%s, 결제=%s, 재고=%d%n",
                shipSuccess.get(), shipRejected.get(), cancelSuccess.get(), cancelRejected.get(),
                unexpected.get(), order, delivery, payment, stock);

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(finished).as("60초 안에 모든 요청이 끝났는지").isTrue();
            softly.assertThat(unexpected.get()).as("예상 밖 실패").isZero();
            softly.assertThat(shipSuccess.get() + cancelSuccess.get()).as("성공한 요청 수").isEqualTo(1);
            if (shipSuccess.get() == 1) {
                // 출고가 먼저 이긴 경우: 취소는 모두 거절되고 환불과 재고 복원이 없다
                softly.assertThat(order).isEqualTo("SHIPPED");
                softly.assertThat(delivery).isEqualTo("SHIPPING");
                softly.assertThat(payment).isEqualTo("APPROVED");
                softly.assertThat(stock).isEqualTo(97);
                softly.assertThat(cancelRejected.get()).isEqualTo(10);
            } else {
                // 취소가 먼저 이긴 경우: 출고는 모두 거절되고 환불과 재고 복원이 한 번 일어난다
                softly.assertThat(order).isEqualTo("CANCELED");
                softly.assertThat(delivery).isEqualTo("READY");
                softly.assertThat(payment).isEqualTo("REFUNDED");
                softly.assertThat(stock).isEqualTo(100);
                softly.assertThat(shipRejected.get()).isEqualTo(10);
            }
        });
        verify(pgClient, times(cancelSuccess.get())).refund(anyString(), anyLong());
    }

    // 성공이면 ok, 상태 때문에 거절되면 rejected, 그 밖의 실패는 unexpected로 센다
    private void attempt(AtomicInteger ok, AtomicInteger rejected, AtomicInteger unexpected,
                         Runnable action) {
        try {
            action.run();
            ok.incrementAndGet();
        } catch (BusinessException e) {
            if (e.getErrorCode() == ErrorCode.INVALID_ORDER_STATE) {
                rejected.incrementAndGet();
            } else {
                unexpected.incrementAndGet();
            }
        } catch (Exception e) {
            unexpected.incrementAndGet();
        }
    }

    // 작업마다 스레드를 하나씩 만들어 모두 준비된 뒤 동시에 출발시킨다
    private boolean runConcurrently(List<Runnable> tasks) throws InterruptedException {
        int total = tasks.size();
        ExecutorService executor = Executors.newFixedThreadPool(total);
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(total);
        for (Runnable task : tasks) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    task.run();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        ready.await();
        start.countDown();
        boolean finished = done.await(60, TimeUnit.SECONDS);
        executor.shutdown();
        return finished;
    }
}
