package com.example.shop.auth;

import com.example.shop.TestcontainersConfiguration;
import com.example.shop.auth.service.JwtTokenService;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.member.domain.Role;
import com.example.shop.member.repository.MemberRepository;
import com.example.shop.order.dto.DeliveryRequest;
import com.example.shop.order.dto.OrderCreateRequest;
import com.example.shop.order.dto.OrderLineRequest;
import com.example.shop.order.service.OrderService;
import com.example.shop.product.domain.Product;
import com.example.shop.product.domain.Stock;
import com.example.shop.product.repository.ProductRepository;
import com.example.shop.product.repository.StockRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 로그인과 JWT 접근 규칙을 실제 보안 필터 체인과 MySQL(Testcontainers)로 검증한다
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AuthAccessIntegrationTest {

    private static final String PASSWORD = "password123";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    MemberRepository memberRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JwtTokenService jwtTokenService;

    @Autowired
    OrderService orderService;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    StockRepository stockRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private Member user;
    private Member admin;

    @BeforeEach
    void setUp() {
        cleanUp();
        user = saveMember("user@example.com", Role.USER);
        admin = saveMember("admin@example.com", Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    private void cleanUp() {
        for (String table : List.of("payment", "delivery", "order_item", "orders",
                "cart_item", "stock", "product", "member")) {
            jdbcTemplate.execute("DELETE FROM " + table);
        }
    }

    private Member saveMember(String email, Role role) {
        Member member = Member.create(email, passwordEncoder.encode(PASSWORD),
                "Tester", "010-1234-5678", new Address("06236", "Seoul", "101"));
        if (role == Role.ADMIN) {
            // 관리자는 가입 API로 만들 수 없어서(항상 USER) DB에서 직접 올리려야 한다
            member = memberRepository.save(member);
            jdbcTemplate.update("UPDATE member SET role = 'ADMIN' WHERE id = ?", member.getId());
            return memberRepository.findById(member.getId()).orElseThrow();
        }
        return memberRepository.save(member);
    }

    private String bearer(Member member) {
        return "Bearer " + jwtTokenService.issue(member).value();
    }

    private String loginBody(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    // ---------- 로그인 ----------

    @Test
    void login_withValidCredentials_returnsBearerToken() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("user@example.com", PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.expiresIn").value(3600));
    }

    @Test
    void login_withWrongPassword_returns401() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("user@example.com", "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void login_withUnknownEmail_returnsSameResponseAsWrongPassword() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("nobody@example.com", PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    void issuedToken_canBeUsedToCallProtectedApi() throws Exception {
        // 로그인으로 받은 토큰을 그대로 헤더에 넣어 보호된 API(장바구니)를 호출한다
        String response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("user@example.com", PASSWORD)))
                .andReturn().getResponse().getContentAsString();
        String token = com.jayway.jsonpath.JsonPath.read(response, "$.data.accessToken");

        mockMvc.perform(get("/api/cart").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    // ---------- 인증(401) ----------

    @Test
    void protectedApi_withoutToken_returns401InApiResponseFormat() throws Exception {
        mockMvc.perform(get("/api/cart"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Authentication is required"));
    }

    @Test
    void protectedApi_withGarbageToken_returns401() throws Exception {
        mockMvc.perform(get("/api/cart").header("Authorization", "Bearer not-a-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedApi_withTamperedToken_returns401() throws Exception {
        String token = jwtTokenService.issue(user).value();
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + parts[1] + "." + "A" + parts[2].substring(1);

        mockMvc.perform(get("/api/cart").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void oldXMemberIdHeader_isNoLongerAccepted() throws Exception {
        // 예전 임시 방식(X-Member-Id) 사용 불가
        mockMvc.perform(get("/api/cart").header("X-Member-Id", user.getId()))
                .andExpect(status().isUnauthorized());
    }

    // ---------- 권한(403) ----------

    @Test
    void adminApi_withUserToken_returns403() throws Exception {
        mockMvc.perform(post("/api/admin/orders/20260101000001/ship")
                        .header("Authorization", bearer(user)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Access is denied"));
    }

    @Test
    void adminApi_withoutToken_returns401() throws Exception {
        mockMvc.perform(post("/api/admin/orders/20260101000001/ship"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminApi_withAdminToken_passesSecurity() throws Exception {
        // 권한은 통과하고, 없는 주문이라 404 에러를 발생시킨다
        mockMvc.perform(post("/api/admin/orders/20260101000001/ship")
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isNotFound());
    }

    @Test
    void productCreate_withUserToken_returns403() throws Exception {
        mockMvc.perform(post("/api/products")
                        .header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Keyboard\",\"price\":50000,\"initialStock\":10}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void productCreate_withAdminToken_returns201() throws Exception {
        mockMvc.perform(post("/api/products")
                        .header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Keyboard\",\"price\":50000,\"initialStock\":10}"))
                .andExpect(status().isCreated());
    }

    // ---------- 공개 API ----------

    @Test
    void publicApis_workWithoutToken() throws Exception {
        mockMvc.perform(get("/api/products")).andExpect(status().isOk());
        mockMvc.perform(get("/api/health")).andExpect(status().isOk());
        mockMvc.perform(post("/api/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"new@example.com\",\"password\":\"password123\","
                                + "\"name\":\"New\"}"))
                .andExpect(status().isCreated());
    }

    // ---------- 다른 회원 데이터 접근 ----------

    @Test
    void order_ofAnotherMember_isNotFoundEvenWithValidToken() throws Exception {
        // 관리자 계정이 만든 실제 주문을 유효한 토큰을 가진 일반 회원이 조회한다
        Product product = productRepository.save(Product.create("Keyboard", 50000));
        stockRepository.save(Stock.create(product.getId(), 10));
        String orderNumber = orderService.createOrder(admin.getId(), new OrderCreateRequest(
                List.of(new OrderLineRequest(product.getId(), 1)),
                new DeliveryRequest("Receiver", "010-9999-9999", "12345", "Busan", "202")))
                .orderNumber();

        // admin은 조회할 수 있고
        mockMvc.perform(get("/api/orders/" + orderNumber).header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        // 다른 회원은 404 에러 발생(IDOR 방어: 주문이 존재하는지조차 드러내지 않는다)
        mockMvc.perform(get("/api/orders/" + orderNumber).header("Authorization", bearer(user)))
                .andExpect(status().isNotFound());
    }
}
