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
import com.example.shop.order.repository.OrderRepository;
import com.example.shop.product.domain.Product;
import com.example.shop.product.domain.Stock;
import com.example.shop.product.repository.ProductRepository;
import com.example.shop.product.repository.StockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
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

    // 주문 생성의 핵심 흐름. lines는 상품 ID 오름차순으로 정렬된 (상품ID → 수량)
    private OrderResponse placeOrder(Member member, Map<Long, Integer> lines,
                                     DeliveryRequest deliveryRequest) {
        // 1) 배송지를 확정한다 (요청 값이 없으면 회원 프로필에서)
        DeliveryRequest delivery = resolveDelivery(member, deliveryRequest);

        // 2) 상품과 재고를 IN 쿼리로 가져온다 (N+1 방지)
        //    재고는 비관적 락(SELECT ... FOR UPDATE)으로 조회해 커밋될 때까지 다른 주문이 기다리게 한다
        List<Long> productIds = List.copyOf(lines.keySet());
        Map<Long, Product> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<Long, Stock> stocks = stockRepository.findByProductIdInForUpdate(productIds).stream()
                .collect(Collectors.toMap(Stock::getProductId, Function.identity()));

        // 3) 항목마다 판매 가능 여부 확인 -> 재고 차감 -> 이름/가격 스냅샷
        List<OrderItem> items = lines.entrySet().stream()
                .map(entry -> {
                    Product product = products.get(entry.getKey());
                    if (product == null) {
                        throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND);
                    }
                    if (!product.isOrderable()) {
                        throw new BusinessException(ErrorCode.PRODUCT_NOT_ON_SALE);
                    }
                    Stock stock = stocks.get(entry.getKey());
                    if (stock == null) {
                        throw new BusinessException(ErrorCode.OUT_OF_STOCK);
                    }
                    // 재고 행을 비관적 락으로 잡은 상태에서 차감한다 (커밋될 때까지 다른 주문은 대기)
                    stock.decrease(entry.getValue());
                    return OrderItem.create(product.getId(), product.getName(),
                            product.getPrice(), entry.getValue());
                })
                .toList();

        // 4) 타임스탬프는 주문 시 한번만 찍어서 주문번호의 날짜와 주문 시각에 사용한다
        LocalDateTime now = LocalDateTime.now();
        String orderNumber = generateUniqueOrderNumber(now.toLocalDate());

        // 5) 주문과 배송 정보를 저장한다 (주문 저장 시 ID가 부여되므로 배송에서도 그 ID를 쓴다)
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
