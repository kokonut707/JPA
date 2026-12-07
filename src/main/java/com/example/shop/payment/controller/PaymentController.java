package com.example.shop.payment.controller;

import com.example.shop.common.response.ApiResponse;
import com.example.shop.payment.dto.PaymentResponse;
import com.example.shop.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    // 같은 Idempotency-Key로 다시 요청하면 PG를 다시 호출하지 않고 처음 결과를 돌려준다
    // TODO: X-Member-Id 헤더는 JWT 인증 정보로 교체 예정
    @PostMapping("/{orderNumber}/payments")
    public ApiResponse<PaymentResponse> pay(@RequestHeader("X-Member-Id") Long memberId,
                                            @RequestHeader("Idempotency-Key") String idempotencyKey,
                                            @PathVariable String orderNumber) {
        return ApiResponse.ok(paymentService.pay(memberId, orderNumber, idempotencyKey));
    }
}
