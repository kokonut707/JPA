package com.example.shop.order.service;

import com.example.shop.cart.domain.CartItem;
import com.example.shop.cart.repository.CartItemRepository;
import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Address;
import com.example.shop.member.domain.Member;
import com.example.shop.member.repository.MemberRepository;
import com.example.shop.order.domain.Delivery;
import com.example.shop.order.domain.Order;
import com.example.shop.order.domain.OrderItem;
import com.example.shop.order.domain.OrderNumberGenerator;
import com.example.shop.order.dto.DeliveryRequest;
import com.example.shop.order.dto.OrderCreateRequest;
import com.example.shop.order.dto.OrderFromCartRequest;
import com.example.shop.order.dto.OrderLineRequest;
import com.example.shop.order.dto.OrderResponse;
import com.example.shop.order.repository.DeliveryRepository;
import com.example.shop.order.domain.OrderStatus;
import com.example.shop.order.repository.OrderRepository;
import com.example.shop.payment.domain.Payment;
import com.example.shop.payment.domain.PaymentStatus;
import com.example.shop.payment.pg.PgClient;
import com.example.shop.payment.pg.PgResponse;
import com.example.shop.payment.repository.PaymentRepository;
import com.example.shop.product.domain.Product;
import com.example.shop.product.repository.ProductRepository;
import com.example.shop.product.repository.StockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderService {

    // 주문번호가 겹쳤을 때 다시 시도하는 최대 횟수
    private static final int ORDER_NUMBER_MAX_ATTEMPTS = 5;

    private final OrderRepository orderRepository;
    private final DeliveryRepository deliveryRepository;
    private final MemberRepository memberRepository;
    private final ProductRepository productRepository;
    private final StockRepository stockRepository;
    private final CartItemRepository cartItemRepository;
    private final PaymentRepository paymentRepository;
    private final PgClient pgClient;

    @Transactional
    public OrderResponse createOrder(Long memberId, OrderCreateRequest req) {
        Member member = findMember(memberId);

        // 같은 상품이 여러 줄이면 수량을 합치고, 상품 ID 오름차순으로 정렬한다
        Map<Long, Integer> lines = new TreeMap<>();
        for (OrderLineRequest line : req.items()) {
            lines.merge(line.productId(), line.quantity(), Integer::sum);
        }
        return placeOrder(member, lines, req.delivery());
    }

    // 장바구니에 담긴 상품을 전부 주문하고, 성공하면 장바구니를 비운다
    @Transactional
    public OrderResponse createOrderFromCart(Long memberId, OrderFromCartRequest req) {
        Member member = findMember(memberId);

        List<CartItem> cartItems = cartItemRepository.findByMemberIdOrderByIdAsc(memberId);
        if (cartItems.isEmpty()) {
            throw new BusinessException(ErrorCode.EMPTY_CART);
        }

        Map<Long, Integer> lines = new TreeMap<>();
        for (CartItem item : cartItems) {
            lines.merge(item.getProductId(), item.getQuantity(), Integer::sum);
        }
        OrderResponse response = placeOrder(member, lines, req == null ? null : req.delivery());

        // 주문이 실패하면 예외로 롤백되어 삭제되지 않고 장바구니에 그대로 남는다
        cartItemRepository.deleteAll(cartItems);
        return response;
    }

    // 주문 취소: 상태를 CANCELED로 바꾸고 주문한 수량만큼 재고를 되돌린다.
    // 상태 변경과 재고 복원은 한 트랜잭션이라 중간에 실패하면 둘 다 롤백된다
    @Transactional
    public OrderResponse cancelOrder(Long memberId, String orderNumber) {
        // 본인의 주문만 조회하고(남의 주문은 404), 주문 행을 잠가서 읽는다.
        // 같은 주문을 동시에 취소해도 먼저 온 한 요청만 취소에 성공하므로 재고는 한 번만 복원된다
        Order order = orderRepository.findForUpdate(orderNumber, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        // 결제 완료 상태였는지는 상태를 바꾸기 전에 기억해 둔다 (환불 여부를 정하는 기준)
        boolean wasPaid = order.getStatus() == OrderStatus.PAID;

        // 취소할 수 없는 상태(배송 중, 배송 완료, 이미 취소)면 INVALID_ORDER_STATE
        order.cancel();

        restoreStock(order, LocalDateTime.now());

        // 결제 완료 상태였다면 PG에 환불을 요청하고 결제를 REFUNDED로 바꾼다.
        // PG 호출은 되돌릴 수 없으므로 DB에서 실패할 수 있는 작업(재고 복원)을 먼저 끝내고 마지막에 부른다.
        // 환불이 거절되면 예외로 롤백되어 주문은 PAID, 재고는 그대로 남는다
        if (wasPaid) {
            Payment payment = paymentRepository.findByOrderId(order.getId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR));
            if (payment.getStatus() != PaymentStatus.APPROVED) {
                throw new BusinessException(ErrorCode.INVALID_PAYMENT_STATE);
            }
            PgResponse refund = pgClient.refund(payment.getPgTxId(), payment.getAmount());
            if (!refund.success()) {
                throw new BusinessException(ErrorCode.REFUND_FAILED);
            }
            payment.refund();
        }

        // 주문에는 항상 배송 정보가 함께 저장된다. (없으면 잘못된 데이터)
        Delivery delivery = deliveryRepository.findByOrderId(order.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR));
        return OrderResponse.of(order, delivery);
    }

    // 결제 기한(threshold)이 지난 미결제 주문이면 취소하고 재고를 되돌린다. 취소했으면 true.
    // 자동 취소 스케줄러가 주문마다 따로 호출하므로 주문마다 별도 트랜잭션이다
    @Transactional
    public boolean expireIfUnpaid(String orderNumber, LocalDateTime threshold) {
        // 주문 행을 잠가서 읽는다. 같은 주문의 결제, 취소와 동시에 와도 한 번에 하나씩만 처리된다
        Order order = orderRepository.findByOrderNumberForUpdate(orderNumber).orElse(null);
        if (order == null) {
            return false;
        }
        // 잠금을 잡은 뒤 상태를 다시 확인한다. 조회한 뒤 결제되었거나 이미 취소되었을 수 있다
        if (order.getStatus() != OrderStatus.PENDING || !order.getOrderedAt().isBefore(threshold)) {
            return false;
        }
        order.cancel();
        restoreStock(order, LocalDateTime.now());
        return true;
    }

    // 주문한 수량만큼 재고를 되돌린다. 상품 ID 오름차순으로 복원해 주문 생성과 같은 순서로 재고 행을 건드려 데드락을 피한다
    private void restoreStock(Order order, LocalDateTime now) {
        Map<Long, Integer> quantities = new TreeMap<>();
        for (OrderItem item : order.getItems()) {
            quantities.merge(item.getProductId(), item.getQuantity(), Integer::sum);
        }
        for (Map.Entry<Long, Integer> entry : quantities.entrySet()) {
            int updated = stockRepository.increase(entry.getKey(), entry.getValue(), now);
            if (updated == 0) {
                // 주문이 있는데 재고 행이 없으면 잘못된 데이터이므로 롤백한다
                throw new BusinessException(ErrorCode.INTERNAL_ERROR);
            }
        }
    }

    // 주문 생성의 핵심 흐름. lines는 상품 ID 오름차순으로 정렬된 (상품ID → 수량)
    private OrderResponse placeOrder(Member member, Map<Long, Integer> lines,
                                     DeliveryRequest deliveryRequest) {
        // 1) 배송지를 확정한다 (요청 값이 없으면 회원 프로필에서)
        DeliveryRequest delivery = resolveDelivery(member, deliveryRequest);

        // 2) 시각은 한 번만 읽어 재고 수정 시각, 주문번호 날짜, 주문 시각에서 같이 쓴다
        LocalDateTime now = LocalDateTime.now();

        // 3) 상품을 IN 쿼리로 가져온다 (N+1 방지)
        List<Long> productIds = List.copyOf(lines.keySet());
        Map<Long, Product> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        // 4) 항목마다 판매 가능 여부 확인 -> 재고 차감 -> 이름/가격 스냅샷 (상품 ID 오름차순)
        List<OrderItem> items = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : lines.entrySet()) {
            Product product = products.get(entry.getKey());
            if (product == null) {
                throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND);
            }
            if (!product.isOrderable()) {
                throw new BusinessException(ErrorCode.PRODUCT_NOT_ON_SALE);
            }
            // 조건부 UPDATE 한 번으로 "재고가 충분하면 차감"을 원자적으로 처리한다.
            // 갱신된 행이 0건이면 재고 부족 (재고 행이 없는 경우도 같은 결과)
            int updated = stockRepository.decreaseIfEnough(product.getId(), entry.getValue(), now);
            if (updated == 0) {
                throw new BusinessException(ErrorCode.OUT_OF_STOCK);
            }
            items.add(OrderItem.create(product.getId(), product.getName(),
                    product.getPrice(), entry.getValue()));
        }

        // 5) 주문번호 생성 (같은 시각의 날짜 사용)
        String orderNumber = generateUniqueOrderNumber(now.toLocalDate());

        // 6) 주문과 배송 정보 저장 (주문 저장 시 ID가 부여되므로 배송에서도 그 ID를 사용한다)
        Order order = orderRepository.save(Order.create(orderNumber, member, items, now));
        Delivery savedDelivery = deliveryRepository.save(Delivery.create(order.getId(),
                delivery.receiverName(), delivery.receiverPhone(),
                delivery.zipcode(), delivery.address1(), delivery.address2()));

        return OrderResponse.of(order, savedDelivery);
    }

    private DeliveryRequest resolveDelivery(Member member, DeliveryRequest request) {
        if (request != null) {
            return request;
        }
        // 요청에 배송지가 없으면 회원 프로필을 쓴다. (프로필이 비어 있으면 주문 불가능)
        Address address = member.getAddress();
        if (address == null
                || isBlank(member.getName()) || isBlank(member.getPhone())
                || isBlank(address.getZipcode()) || isBlank(address.getAddress1())) {
            throw new BusinessException(ErrorCode.DELIVERY_INFO_REQUIRED);
        }
        return new DeliveryRequest(member.getName(), member.getPhone(),
                address.getZipcode(), address.getAddress1(), address.getAddress2());
    }

    private String generateUniqueOrderNumber(LocalDate date) {
        for (int i = 0; i < ORDER_NUMBER_MAX_ATTEMPTS; i++) {
            String candidate = OrderNumberGenerator.generate(date);
            if (!orderRepository.existsByOrderNumber(candidate)) {
                return candidate;
            }
        }
        // 무한 루프를 막기 위해 5번 재시도 상한을 둔다
        throw new BusinessException(ErrorCode.INTERNAL_ERROR);
    }

    private Member findMember(Long memberId) {
        return memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
