package com.example.payment.api

import com.example.payment.domain.PaymentStatus
import com.example.payment.service.PaymentService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 고객 결제 API. 회원 ID 는 게이트웨이가 넣어 주는 X-Member-Id 헤더로 받는다. */
@Tag(name = "Payment", description = "결제 API (로그인 필요)")
@RestController
@RequestMapping("/api/v1/payments")
class PaymentController(
    private val paymentService: PaymentService,
) {
    @Operation(summary = "결제 요청", description = "모의 PG 로 즉시 승인. 1,000만 원 초과 시 한도 초과로 거절(FAILED 기록)")
    @ApiResponse(responseCode = "201", description = "승인 (APPROVED)")
    @ApiResponse(responseCode = "402", description = "PG 거절 (FAILED 로 기록됨)")
    @ApiResponse(responseCode = "409", description = "이미 결제된 주문")
    @PostMapping
    fun pay(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @RequestBody request: PaymentRequest,
    ): ResponseEntity<PaymentResponse> {
        val payment = paymentService.pay(memberId, request)
        val status = if (payment.status == PaymentStatus.APPROVED) HttpStatus.CREATED else HttpStatus.PAYMENT_REQUIRED
        return ResponseEntity.status(status).body(payment)
    }

    @Operation(summary = "내 결제 목록", description = "주문 ID 로 거를 수 있음. 최신순")
    @GetMapping
    fun getMyPayments(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @Parameter(description = "주문 ID") @RequestParam(required = false) orderId: Long?,
    ): List<PaymentResponse> = paymentService.getMyPayments(memberId, orderId)

    @Operation(summary = "내 결제 상세")
    @ApiResponse(responseCode = "404", description = "없는 결제 또는 다른 회원의 결제")
    @GetMapping("/{paymentId}")
    fun getMyPayment(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @PathVariable paymentId: Long,
    ): PaymentResponse = paymentService.getMyPayment(memberId, paymentId)

    @Operation(summary = "결제 취소(환불)", description = "승인(APPROVED)된 결제만 가능")
    @ApiResponse(responseCode = "409", description = "취소할 수 없는 상태")
    @PostMapping("/{paymentId}/cancel")
    fun cancel(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @PathVariable paymentId: Long,
    ): PaymentResponse = paymentService.cancel(memberId, paymentId)

    companion object {
        const val MEMBER_ID = "X-Member-Id"
    }
}
