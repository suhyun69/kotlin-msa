package com.example.payment.api

import com.example.payment.domain.Payment
import com.example.payment.domain.PaymentMethod
import com.example.payment.domain.PaymentStatus
import java.time.LocalDateTime

// 결제 요청. 금액은 주문 총액 (06장에서 주문 서비스 조회로 검증)
data class PaymentRequest(
    val orderId: Long,
    val amount: Long,
    val method: PaymentMethod,
)

data class PaymentResponse(
    val id: Long,
    val orderId: Long,
    val memberId: Long,
    val amount: Long,
    val method: PaymentMethod,
    val status: PaymentStatus,
    val paymentKey: String?,
    val failureReason: String?,
    val approvedAt: LocalDateTime?,
    val cancelledAt: LocalDateTime?,
)

fun Payment.toResponse() = PaymentResponse(
    id = id!!,
    orderId = orderId,
    memberId = memberId,
    amount = amount,
    method = method,
    status = status,
    paymentKey = paymentKey,
    failureReason = failureReason,
    approvedAt = approvedAt,
    cancelledAt = cancelledAt,
)
