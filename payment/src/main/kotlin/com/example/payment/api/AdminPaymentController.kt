package com.example.payment.api

import com.example.payment.domain.PaymentStatus
import com.example.payment.service.PaymentService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

// 관리자 결제 조회 API (게이트웨이가 /api/v1/admin/ 하위 경로에 ADMIN 역할 검사)
@Tag(name = "Admin - Payment", description = "결제 관리 API (ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/payments")
class AdminPaymentController(
    private val paymentService: PaymentService,
) {
    @Operation(summary = "전체 결제 목록", description = "상태로 거를 수 있음. 최신순")
    @GetMapping
    fun getPayments(
        @Parameter(description = "결제 상태") @RequestParam(required = false) status: PaymentStatus?,
    ): List<PaymentResponse> = paymentService.getAllPayments(status)
}
