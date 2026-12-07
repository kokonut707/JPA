package com.example.shop.order.service;

import com.example.shop.TestcontainersConfiguration;
import com.example.shop.common.response.PageResponse;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.member.repository.MemberRepository;
import com.example.shop.order.dto.DeliveryRequest;
import com.example.shop.order.dto.OrderCreateRequest;
import com.example.shop.order.dto.OrderLineRequest;
import com.example.shop.order.dto.OrderSummaryResponse;
import com.example.shop.product.domain.Product;
import com.example.shop.product.domain.Stock;
import com.example.shop.product.repository.ProductRepository;
import com.example.shop.product.repository.StockRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 주문 목록 조회가 실행하는 SQL 수를 Hibernate 통계로 센다.
// 주문 25건(각각 상품 2개)을 만들어 두고 페이지 크기를 바꿔 가며 측정한다.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class OrderListQueryCountTest {

    private static final int ORDER_COUNT = 25;

    @Autowired
    OrderQueryService orderQueryService;

    @Autowired
    OrderService orderService;

    @Autowired
    MemberRepository memberRepository;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    StockRepository stockRepository;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private Long memberId;

    @BeforeEach
    void setUp() {
        cleanUp();
        memberId = memberRepository.save(Member.create("query@example.com", "encoded",
                "Tester", "010-1234-5678", new Address("06236", "Seoul", "101"))).getId();
        Long keyboard = createProduct("Keyboard");
        Long mouse = createProduct("Mouse");
        for (int i = 0; i < ORDER_COUNT; i++) {
            orderService.createOrder(memberId, new OrderCreateRequest(
                    List.of(new OrderLineRequest(keyboard, 1), new OrderLineRequest(mouse, 1)),
                    new DeliveryRequest("Receiver", "010-9999-9999", "12345", "Busan", "202")));
        }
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

    private Long createProduct(String name) {
        Product product = productRepository.save(Product.create(name, 50000));
        stockRepository.save(Stock.create(product.getId(), 1000));
        return product.getId();
    }

    private Statistics statistics() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    // 목록 조회 한 번이 실행한 SQL(PreparedStatement) 수와 그때의 응답을 돌려준다
    private record Measured(long queries, PageResponse<OrderSummaryResponse> response) {
    }

    private Measured measure(int pageSize) {
        Statistics statistics = statistics();
        statistics.clear();
        PageResponse<OrderSummaryResponse> response = orderQueryService.getOrders(memberId,
                PageRequest.of(0, pageSize, Sort.by(Sort.Direction.DESC, "orderedAt")));
        return new Measured(statistics.getPrepareStatementCount(), response);
    }

    @Test
    void listQueryCount_byPageSize() {
        Measured size5 = measure(5);
        Measured size10 = measure(10);
        Measured size20 = measure(20);

        System.out.printf("[목록 쿼리 수] 주문 %d건 기준 -> 페이지 크기 5: %d개, 10: %d개, 20: %d개%n",
                ORDER_COUNT, size5.queries(), size10.queries(), size20.queries());

        // 페이지 크기(= 주문 수)와 상관없이 목록 1 + 개수 1 + 항목 1 = 3개로 일정해야 한다 (수정 전: 7, 12, 22개)
        assertThat(size5.queries()).as("페이지 크기 5").isEqualTo(3);
        assertThat(size10.queries()).as("페이지 크기 10").isEqualTo(3);
        assertThat(size20.queries()).as("페이지 크기 20").isEqualTo(3);

        // 쿼리 수와 상관없이 응답 내용은 항상 맞아야 한다 (항목 2개, 첫 항목 이름)
        for (Measured measured : List.of(size5, size10, size20)) {
            assertThat(measured.response().content()).isNotEmpty()
                    .allSatisfy(summary -> {
                        assertThat(summary.itemCount()).isEqualTo(2);
                        assertThat(summary.firstItemName()).isEqualTo("Keyboard");
                    });
        }
        assertThat(size5.response().totalElements()).isEqualTo(ORDER_COUNT);
        assertThat(size10.response().content()).hasSize(10);
    }
}
