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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    OrderRepository orderRepository;

    @Mock
    DeliveryRepository deliveryRepository;

    @Mock
    MemberRepository memberRepository;

    @Mock
    ProductRepository productRepository;

    @Mock
    StockRepository stockRepository;

    @Mock
    CartItemRepository cartItemRepository;

    @InjectMocks
    OrderService orderService;

    private Member member() {
        return Member.create("a@example.com", "encoded", "Tester", "010-1234-5678",
                new Address("06236", "Seoul", "101"));
    }

    private Product product(Long id, String name, long price) {
        Product product = Product.create(name, price);
        ReflectionTestUtils.setField(product, "id", id);
        return product;
    }

    private DeliveryRequest delivery() {
        return new DeliveryRequest("Receiver", "010-9999-9999", "12345", "Busan", "202");
    }

    // 저장 호출이 들어온 객체를 그대로 돌려준다 (ID 부여는 DB가 하므로 테스트에서는 생략)
    private void stubSaves() {
        given(orderRepository.existsByOrderNumber(anyString())).willReturn(false);
        given(orderRepository.save(any(Order.class))).willAnswer(i -> i.getArgument(0));
        given(deliveryRepository.save(any(Delivery.class))).willAnswer(i -> i.getArgument(0));
    }

    @Test
    void createOrder_decreasesStockAndSnapshotsPrice() {
        Product keyboard = product(1L, "Keyboard", 50000);
        Product mouse = product(2L, "Mouse", 30000);
        Stock keyboardStock = Stock.create(1L, 10);
        Stock mouseStock = Stock.create(2L, 5);
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(productRepository.findAllById(any())).willReturn(List.of(keyboard, mouse));
        given(stockRepository.findByProductIdInForUpdate(any())).willReturn(List.of(keyboardStock, mouseStock));
        stubSaves();

        OrderResponse response = orderService.createOrder(1L, new OrderCreateRequest(
                List.of(new OrderLineRequest(1L, 2), new OrderLineRequest(2L, 1)), delivery()));

        assertThat(keyboardStock.getQuantity()).isEqualTo(8);
        assertThat(mouseStock.getQuantity()).isEqualTo(4);
        assertThat(response.status()).isEqualTo("PENDING");
        assertThat(response.totalAmount()).isEqualTo(130000);
        assertThat(response.items()).hasSize(2);
        assertThat(response.items().get(0).unitPrice()).isEqualTo(50000);
        assertThat(response.orderNumber()).matches("\\d{15}");
        assertThat(response.delivery().receiverName()).isEqualTo("Receiver");
        assertThat(response.delivery().status()).isEqualTo("READY");
    }

    @Test
    void createOrder_sameProductTwice_mergesQuantity() {
        Product keyboard = product(1L, "Keyboard", 50000);
        Stock stock = Stock.create(1L, 10);
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(productRepository.findAllById(any())).willReturn(List.of(keyboard));
        given(stockRepository.findByProductIdInForUpdate(any())).willReturn(List.of(stock));
        stubSaves();

        OrderResponse response = orderService.createOrder(1L, new OrderCreateRequest(
                List.of(new OrderLineRequest(1L, 2), new OrderLineRequest(1L, 3)), delivery()));

        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).quantity()).isEqualTo(5);
        assertThat(stock.getQuantity()).isEqualTo(5);
    }

    @Test
    void createOrder_insufficientStock_throwsAndDoesNotSave() {
        Product keyboard = product(1L, "Keyboard", 50000);
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(productRepository.findAllById(any())).willReturn(List.of(keyboard));
        given(stockRepository.findByProductIdInForUpdate(any())).willReturn(List.of(Stock.create(1L, 1)));

        assertThatThrownBy(() -> orderService.createOrder(1L, new OrderCreateRequest(
                List.of(new OrderLineRequest(1L, 2)), delivery())))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.OUT_OF_STOCK);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void createOrder_hiddenProduct_throws() {
        Product hidden = product(1L, "Keyboard", 50000);
        hidden.hide();
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(productRepository.findAllById(any())).willReturn(List.of(hidden));
        given(stockRepository.findByProductIdInForUpdate(any())).willReturn(List.of(Stock.create(1L, 10)));

        assertThatThrownBy(() -> orderService.createOrder(1L, new OrderCreateRequest(
                List.of(new OrderLineRequest(1L, 1)), delivery())))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PRODUCT_NOT_ON_SALE);
    }

    @Test
    void createOrder_unknownProduct_throws() {
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(productRepository.findAllById(any())).willReturn(List.of());
        given(stockRepository.findByProductIdInForUpdate(any())).willReturn(List.of());

        assertThatThrownBy(() -> orderService.createOrder(1L, new OrderCreateRequest(
                List.of(new OrderLineRequest(999L, 1)), delivery())))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PRODUCT_NOT_FOUND);
    }

    @Test
    void createOrder_withoutDelivery_usesMemberProfile() {
        Product keyboard = product(1L, "Keyboard", 50000);
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(productRepository.findAllById(any())).willReturn(List.of(keyboard));
        given(stockRepository.findByProductIdInForUpdate(any())).willReturn(List.of(Stock.create(1L, 10)));
        stubSaves();

        OrderResponse response = orderService.createOrder(1L, new OrderCreateRequest(
                List.of(new OrderLineRequest(1L, 1)), null));

        assertThat(response.delivery().receiverName()).isEqualTo("Tester");
        assertThat(response.delivery().receiverPhone()).isEqualTo("010-1234-5678");
        assertThat(response.delivery().zipcode()).isEqualTo("06236");
    }

    @Test
    void createOrder_withoutDeliveryAndEmptyProfile_throws() {
        // 배송지 검증이 상품 조회보다 먼저 일어나기 때문에 상품/재고 스터빙은 필요 없다
        Member noProfile = Member.create("b@example.com", "encoded", "Tester", null, null);
        given(memberRepository.findById(1L)).willReturn(Optional.of(noProfile));

        assertThatThrownBy(() -> orderService.createOrder(1L, new OrderCreateRequest(
                List.of(new OrderLineRequest(1L, 1)), null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.DELIVERY_INFO_REQUIRED);
        verify(productRepository, never()).findAllById(any());
    }

    @Test
    void createOrder_orderNumberCollision_retries() {
        Product keyboard = product(1L, "Keyboard", 50000);
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(productRepository.findAllById(any())).willReturn(List.of(keyboard));
        given(stockRepository.findByProductIdInForUpdate(any())).willReturn(List.of(Stock.create(1L, 10)));
        given(orderRepository.existsByOrderNumber(anyString())).willReturn(true, false);
        given(orderRepository.save(any(Order.class))).willAnswer(i -> i.getArgument(0));
        given(deliveryRepository.save(any(Delivery.class))).willAnswer(i -> i.getArgument(0));

        orderService.createOrder(1L, new OrderCreateRequest(
                List.of(new OrderLineRequest(1L, 1)), delivery()));

        verify(orderRepository, times(2)).existsByOrderNumber(anyString());
    }

    @Test
    void createOrderFromCart_emptyCart_throws() {
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(cartItemRepository.findByMemberIdOrderByIdAsc(1L)).willReturn(List.of());

        assertThatThrownBy(() -> orderService.createOrderFromCart(1L, new OrderFromCartRequest(null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.EMPTY_CART);
    }

    @Test
    void createOrderFromCart_success_clearsCart() {
        Product keyboard = product(1L, "Keyboard", 50000);
        List<CartItem> cartItems = List.of(CartItem.create(1L, 1L, 2));
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(cartItemRepository.findByMemberIdOrderByIdAsc(1L)).willReturn(cartItems);
        given(productRepository.findAllById(any())).willReturn(List.of(keyboard));
        given(stockRepository.findByProductIdInForUpdate(any())).willReturn(List.of(Stock.create(1L, 10)));
        stubSaves();

        OrderResponse response = orderService.createOrderFromCart(1L, null);   // 본문 없이 호출

        assertThat(response.totalAmount()).isEqualTo(100000);
        verify(cartItemRepository).deleteAll(cartItems);
    }

    @Test
    void createOrderFromCart_failure_keepsCart() {
        Product hidden = product(1L, "Keyboard", 50000);
        hidden.hide();
        given(memberRepository.findById(1L)).willReturn(Optional.of(member()));
        given(cartItemRepository.findByMemberIdOrderByIdAsc(1L))
                .willReturn(List.of(CartItem.create(1L, 1L, 1)));
        given(productRepository.findAllById(any())).willReturn(List.of(hidden));
        given(stockRepository.findByProductIdInForUpdate(any())).willReturn(List.of(Stock.create(1L, 10)));

        assertThatThrownBy(() -> orderService.createOrderFromCart(1L, null))
                .isInstanceOf(BusinessException.class);
        verify(cartItemRepository, never()).deleteAll(any());
    }
}
