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

// 실제 MySQL(Testcontainers)에서 주문을 동시에 취소해도 재고가 정확히 한 번만 복원되는지 검증한다.
// 스레드마다 별도 트랜잭션이 커밋되어야 하므로 테스트 메서드에 @Transactional을 붙이지 않는다.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OrderCancelConcurrencyTest {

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
        memberId = memberRepository.save(Member.create("cancel@example.com", "encoded",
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

    private String placeOrder(OrderLineRequest... lines) {
        return orderService.createOrder(memberId, new OrderCreateRequest(List.of(lines),
                new DeliveryRequest("Receiver", "010-9999-9999", "12345", "Busan", "202")))
                .orderNumber();
    }

    private int stockOf(Long productId) {
        return stockRepository.findByProductId(productId).orElseThrow().getQuantity();
    }

    private record Result(boolean finished, int success, int invalidState, int unexpected,
                          long elapsedMillis) {
    }

    // 취소 요청마다 스레드를 하나씩 만들어 모두 준비된 뒤 동시에 출발시킨다
    private Result cancelConcurrently(List<String> orderNumbers) throws InterruptedException {
        int total = orderNumbers.size();
        ExecutorService executor = Executors.newFixedThreadPool(total);
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(total);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger invalidState = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();

        for (String orderNumber : orderNumbers) {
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
        long begin = System.nanoTime();
        start.countDown();
        boolean finished = done.await(60, TimeUnit.SECONDS);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin);
        executor.shutdown();
        return new Result(finished, success.get(), invalidState.get(), unexpected.get(), elapsed);
    }

    // 같은 주문을 20번 동시에 취소해도 한 번만 성공하고, 재고는 한 번만 복원되어야 한다
    @Test
    void concurrentCancelsOfSameOrder_restoreStockOnlyOnce() throws InterruptedException {
        Long productId = createProduct("Keyboard", 10);
        String orderNumber = placeOrder(new OrderLineRequest(productId, 3));
        int stockAfterOrder = stockOf(productId);

        Result result = cancelConcurrently(Collections.nCopies(20, orderNumber));

        int finalStock = stockOf(productId);
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE order_number = ?", String.class, orderNumber);
        System.out.printf("[취소 동시성] 요청=20, 주문 수량=3, 주문 후 재고=%d -> 성공=%d, 상태 거절=%d, "
                        + "예상 밖 실패=%d, 최종 재고=%d, 소요=%dms%n",
                stockAfterOrder, result.success(), result.invalidState(), result.unexpected(),
                finalStock, result.elapsedMillis());

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(stockAfterOrder).as("주문 직후 재고").isEqualTo(7);
            softly.assertThat(result.finished()).as("60초 안에 모든 요청이 끝났는지").isTrue();
            softly.assertThat(result.success()).as("취소에 성공한 수").isEqualTo(1);
            softly.assertThat(result.invalidState()).as("이미 취소되어 거절된 수").isEqualTo(19);
            softly.assertThat(result.unexpected()).as("예상 밖 실패").isZero();
            softly.assertThat(finalStock).as("최종 재고(한 번만 복원)").isEqualTo(10);
            softly.assertThat(status).as("주문 상태").isEqualTo("CANCELED");
        });
    }

    // 상품을 반대 순서로 담은 주문 20건을 동시에 취소해도 데드락 없이 모두 복원되는지 확인한다
    // 주문 생성 때 항목이 상품 ID 순서로 저장되고, 취소도 같은 순서로 복원하므로 재고 행 갱신 순서가 항상 같다
    @Test
    void concurrentCancelsWithOppositeLineOrder_doNotDeadlock() throws InterruptedException {
        Long a = createProduct("Keyboard", 20);
        Long b = createProduct("Mouse", 20);
        List<String> orderNumbers = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            orderNumbers.add(placeOrder(new OrderLineRequest(a, 1), new OrderLineRequest(b, 1)));
            orderNumbers.add(placeOrder(new OrderLineRequest(b, 1), new OrderLineRequest(a, 1)));
        }
        int stockAAfterOrder = stockOf(a);
        int stockBAfterOrder = stockOf(b);

        Result result = cancelConcurrently(orderNumbers);

        int stockA = stockOf(a);
        int stockB = stockOf(b);
        System.out.printf("[취소 데드락 확인] 주문=20, 주문 후 재고 A=%d B=%d -> 성공=%d, 상태 거절=%d, "
                        + "예상 밖 실패=%d, 재고 A=%d, 재고 B=%d, 소요=%dms%n",
                stockAAfterOrder, stockBAfterOrder, result.success(), result.invalidState(),
                result.unexpected(), stockA, stockB, result.elapsedMillis());

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(stockAAfterOrder).as("주문 직후 재고 A").isZero();
            softly.assertThat(stockBAfterOrder).as("주문 직후 재고 B").isZero();
            softly.assertThat(result.finished()).as("60초 안에 모든 요청이 끝났는지").isTrue();
            softly.assertThat(result.success()).as("취소에 성공한 수").isEqualTo(20);
            softly.assertThat(result.unexpected()).as("예상 밖 실패(데드락 포함)").isZero();
            softly.assertThat(stockA).as("복원된 재고 A").isEqualTo(20);
            softly.assertThat(stockB).as("복원된 재고 B").isEqualTo(20);
        });
    }
}
