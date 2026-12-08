package com.example.shop.order.service;

import com.example.shop.TestcontainersConfiguration;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.member.repository.MemberRepository;
import com.example.shop.order.dto.DeliveryRequest;
import com.example.shop.order.dto.OrderCreateRequest;
import com.example.shop.order.dto.OrderLineRequest;
import com.example.shop.payment.service.PaymentService;
import com.example.shop.product.domain.Product;
import com.example.shop.product.domain.Stock;
import com.example.shop.product.repository.ProductRepository;
import com.example.shop.product.repository.StockRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

// 미결제 주문 자동 취소를 실제 MySQL(Testcontainers)에서 검증한다.
// 스케줄러는 꺼서 백그라운드 실행이 테스트에 끼어들지 않게 하고, 서비스를 직접 호출한다.
// 한 번에 처리하는 건수를 2로 줄여서 배치 한도도 확인한다.
// 스레드마다 별도 트랜잭션이 커밋되어야 하므로 테스트 메서드에 @Transactional을 붙이지 않는다.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
        "app.order.expiration.scheduler-enabled=false",
        "app.order.expiration.batch-size=2"
})
class OrderExpirationIntegrationTest {

    @Autowired
    OrderService orderService;

    @Autowired
    OrderExpirationService expirationService;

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

    private Long memberId;
    private Long productId;

    @BeforeEach
    void setUp() {
        cleanUp();
        memberId = memberRepository.save(Member.create("expire@example.com", "encoded",
                "Tester", "010-1234-5678", new Address("06236", "Seoul", "101"))).getId();
        productId = productRepository.save(Product.create("Keyboard", 50000)).getId();
        stockRepository.save(Stock.create(productId, 100));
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

    // 주문 시각을 과거로 바꿔서 결제 기한(30분)이 지난 주문처럼 만든다
    private void ageOrder(String orderNumber, long minutes) {
        jdbcTemplate.update("UPDATE orders SET ordered_at = ? WHERE order_number = ?",
                LocalDateTime.now().minusMinutes(minutes), orderNumber);
    }

    private String statusOf(String orderNumber) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE order_number = ?", String.class, orderNumber);
    }

    private int stockOf() {
        return jdbcTemplate.queryForObject(
                "SELECT quantity FROM stock WHERE product_id = ?", Integer.class, productId);
    }

    @Test
    void expiredPendingOrder_isCanceledAndStockRestored() {
        String orderNumber = placeOrder(3);
        ageOrder(orderNumber, 31);
        assertThat(stockOf()).isEqualTo(97);

        int canceled = expirationService.expireUnpaidOrders(LocalDateTime.now());

        assertThat(canceled).isEqualTo(1);
        assertThat(statusOf(orderNumber)).isEqualTo("CANCELED");
        assertThat(stockOf()).isEqualTo(100);
    }

    @Test
    void recentPendingOrder_isLeftAlone() {
        String orderNumber = placeOrder(3);
        ageOrder(orderNumber, 29);

        int canceled = expirationService.expireUnpaidOrders(LocalDateTime.now());

        assertThat(canceled).isZero();
        assertThat(statusOf(orderNumber)).isEqualTo("PENDING");
        assertThat(stockOf()).isEqualTo(97);
    }

    @Test
    void oldPaidOrder_isLeftAlone() {
        String orderNumber = placeOrder(3);
        paymentService.pay(memberId, orderNumber, "pay-key");
        ageOrder(orderNumber, 120);

        int canceled = expirationService.expireUnpaidOrders(LocalDateTime.now());

        assertThat(canceled).isZero();
        assertThat(statusOf(orderNumber)).isEqualTo("PAID");
        assertThat(stockOf()).isEqualTo(97);
    }

    @Test
    void runningTwice_doesNotRestoreStockTwice() {
        String orderNumber = placeOrder(3);
        ageOrder(orderNumber, 31);

        int first = expirationService.expireUnpaidOrders(LocalDateTime.now());
        int second = expirationService.expireUnpaidOrders(LocalDateTime.now());

        assertThat(first).isEqualTo(1);
        assertThat(second).isZero();
        assertThat(stockOf()).isEqualTo(100);
    }

    @Test
    void batchSizeLimitsOrdersPerRun_andNextRunContinues() {
        // batch-size가 2이므로 기한이 지난 주문 3건은 두 번에 나눠 처리된다
        for (int i = 0; i < 3; i++) {
            ageOrder(placeOrder(1), 31);
        }
        assertThat(stockOf()).isEqualTo(97);

        assertThat(expirationService.expireUnpaidOrders(LocalDateTime.now())).isEqualTo(2);
        assertThat(stockOf()).isEqualTo(99);

        assertThat(expirationService.expireUnpaidOrders(LocalDateTime.now())).isEqualTo(1);
        assertThat(stockOf()).isEqualTo(100);
    }

    // 같은 주문에 결제와 자동 취소가 동시에 와도 둘 중 하나만 이기고 데이터가 맞아야 한다
    @Test
    void paymentAndExpirationRacing_endConsistently() throws InterruptedException {
        int orders = 20;
        List<String> orderNumbers = new ArrayList<>();
        for (int i = 0; i < orders; i++) {
            String orderNumber = placeOrder(1);
            ageOrder(orderNumber, 31);
            orderNumbers.add(orderNumber);
        }
        assertThat(stockOf()).isEqualTo(100 - orders);

        // 한 번에 처리하는 건수(2)와 상관없이 모든 주문을 경쟁시키려고 주문마다 직접 호출한다
        LocalDateTime threshold = LocalDateTime.now().minusMinutes(30);
        List<Runnable> tasks = new ArrayList<>();
        AtomicInteger unexpected = new AtomicInteger();
        for (String orderNumber : orderNumbers) {
            tasks.add(() -> {
                try {
                    paymentService.pay(memberId, orderNumber, "key-" + orderNumber);
                } catch (BusinessException e) {
                    // 취소가 먼저 이긴 주문의 결제는 상태 때문에 거절된다
                } catch (Exception e) {
                    unexpected.incrementAndGet();
                }
            });
            tasks.add(() -> {
                try {
                    orderService.expireIfUnpaid(orderNumber, threshold);
                } catch (Exception e) {
                    unexpected.incrementAndGet();
                }
            });
        }
        assertThat(runConcurrently(tasks)).isTrue();

        int paid = 0;
        for (String orderNumber : orderNumbers) {
            String status = statusOf(orderNumber);
            // 결제와 취소가 둘 다 성공하거나 둘 다 실패해서 PENDING이 남으면 안 된다
            assertThat(status).isIn("PAID", "CANCELED");
            if (status.equals("PAID")) {
                paid++;
            }
        }
        Integer approved = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment WHERE status = 'APPROVED'", Integer.class);
        assertThat(unexpected.get()).isZero();
        assertThat(approved).isEqualTo(paid);                 // 결제된 주문만 승인 결제가 있다
        assertThat(stockOf()).isEqualTo(100 - paid);          // 취소된 주문의 재고만 복원된다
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
