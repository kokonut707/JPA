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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// 실제 MySQL(Testcontainers)에서 동시 주문을 보내 재고가 정확히 지켜지는지 검증한다.
// 스레드마다 별도 트랜잭션이 커밋되어야 하므로 테스트 메서드에 @Transactional을 붙이지 않는다.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class StockConcurrencyTest {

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

    private Long memberId;

    @BeforeEach
    void setUp() {
        cleanUp();
        memberId = memberRepository.save(Member.create("concurrency@example.com", "encoded",
                "Tester", "010-1234-5678", new Address("06236", "Seoul", "101"))).getId();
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

    private Long createProduct(String name, int stock) {
        Product product = productRepository.save(Product.create(name, 50000));
        stockRepository.save(Stock.create(product.getId(), stock));
        return product.getId();
    }

    private OrderCreateRequest order(OrderLineRequest... lines) {
        return new OrderCreateRequest(List.of(lines),
                new DeliveryRequest("Receiver", "010-9999-9999", "12345", "Busan", "202"));
    }

    private int stockOf(Long productId) {
        return stockRepository.findByProductId(productId).orElseThrow().getQuantity();
    }

    private record Result(boolean finished, int success, int outOfStock, int unexpected,
                          long elapsedMillis) {
    }

    // 요청마다 스레드를 하나씩 만들어 모두 준비된 뒤 동시에 출발시킨다
    private Result runConcurrently(List<OrderCreateRequest> requests) throws InterruptedException {
        int total = requests.size();
        ExecutorService executor = Executors.newFixedThreadPool(total);
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(total);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger outOfStock = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();

        for (OrderCreateRequest request : requests) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    orderService.createOrder(memberId, request);
                    success.incrementAndGet();
                } catch (BusinessException e) {
                    if (e.getErrorCode() == ErrorCode.OUT_OF_STOCK) {
                        outOfStock.incrementAndGet();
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
        long begin = System.nanoTime();
        start.countDown();
        boolean finished = done.await(60, TimeUnit.SECONDS);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin);
        executor.shutdown();
        return new Result(finished, success.get(), outOfStock.get(), unexpected.get(), elapsed);
    }

    @Test
    void concurrentOrders_neverOversell() throws InterruptedException {
        Long productId = createProduct("Keyboard", 10);
        List<OrderCreateRequest> requests =
                Collections.nCopies(100, order(new OrderLineRequest(productId, 1)));

        Result result = runConcurrently(requests);

        int finalStock = stockOf(productId);
        Long orderedQuantity = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM order_item", Long.class);
        System.out.printf("[재고 동시성] 요청=100, 초기 재고=10 -> 성공=%d, 재고부족=%d, 예상 밖 실패=%d, "
                        + "최종 재고=%d, 주문된 수량 합=%d, 소요=%dms%n",
                result.success(), result.outOfStock(), result.unexpected(),
                finalStock, orderedQuantity, result.elapsedMillis());

        // SoftAssertions: 실패 시 기록만 해두고 남은 검증을 계속 수행한 뒤, 마지막에 실패 내역을 한꺼번에 확인한다
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(result.finished()).as("60초 안에 모든 요청이 끝났는지").isTrue();
            softly.assertThat(result.success()).as("성공한 주문 수").isEqualTo(10);
            softly.assertThat(result.outOfStock()).as("재고 부족으로 거절된 수").isEqualTo(90);
            softly.assertThat(result.unexpected()).as("예상 밖 실패").isZero();
            softly.assertThat(finalStock).as("최종 재고").isZero();
            softly.assertThat(orderedQuantity).as("주문된 수량 합").isEqualTo(10L);
        });
    }

    // 상품을 반대 순서로 담은 주문이 섞여도 데드락 없이 끝나는지 확인한다.
    // 서비스가 상품 ID 순서로 정렬해 잠그기 때문에 [A,B]와 [B,A] 요청이 같은 순서로 잠금을 잡는다
    @Test
    void concurrentOrdersWithOppositeLineOrder_doNotDeadlock() throws InterruptedException {
        Long a = createProduct("Keyboard", 20);
        Long b = createProduct("Mouse", 20);
        OrderCreateRequest ab = order(new OrderLineRequest(a, 1), new OrderLineRequest(b, 1));
        OrderCreateRequest ba = order(new OrderLineRequest(b, 1), new OrderLineRequest(a, 1));
        List<OrderCreateRequest> requests = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            requests.add(ab);
            requests.add(ba);
        }

        Result result = runConcurrently(requests);

        int stockA = stockOf(a);
        int stockB = stockOf(b);
        System.out.printf("[데드락 확인] 요청=40, 각 재고=20 -> 성공=%d, 재고부족=%d, 예상 밖 실패=%d, "
                        + "재고 A=%d, 재고 B=%d, 소요=%dms%n",
                result.success(), result.outOfStock(), result.unexpected(),
                stockA, stockB, result.elapsedMillis());

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(result.finished()).as("60초 안에 모든 요청이 끝났는지").isTrue();
            softly.assertThat(result.success()).as("성공한 주문 수").isEqualTo(20);
            softly.assertThat(result.outOfStock()).as("재고 부족으로 거절된 수").isEqualTo(20);
            softly.assertThat(result.unexpected()).as("예상 밖 실패(데드락 포함)").isZero();
            softly.assertThat(stockA).as("재고 A").isZero();
            softly.assertThat(stockB).as("재고 B").isZero();
        });
    }
}