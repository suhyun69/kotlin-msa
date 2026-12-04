package com.example.payment.service

import com.example.payment.api.PaymentRequest
import com.example.payment.api.PaymentResponse
import com.example.payment.api.toResponse
import com.example.payment.domain.Payment
import com.example.payment.domain.PaymentRepository
import com.example.payment.domain.PaymentStatus
import com.example.payment.gateway.PaymentDeclinedException
import com.example.payment.gateway.PaymentGateway
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class PaymentService(
    private val paymentRepository: PaymentRepository,
    private val paymentGateway: PaymentGateway,
) {
    /**
     * 결제 요청 → PG 승인. 거절되어도 실패 이력(FAILED)을 남긴다.
     * 같은 주문에 이미 승인된 결제가 있으면 IllegalStateException (→ 409, 중복 결제 방지)
     */
    @Transactional
    fun pay(memberId: Long, request: PaymentRequest): PaymentResponse {
        require(request.amount > 0) { "결제 금액은 0보다 커야 합니다." }
        check(!paymentRepository.existsByOrderIdAndStatus(request.orderId, PaymentStatus.APPROVED)) {
            "이미 결제된 주문입니다: ${request.orderId}"
        }

        val payment = try {
            val paymentKey = paymentGateway.approve(request.orderId, request.amount, request.method)
            Payment.approved(request.orderId, memberId, request.amount, request.method, paymentKey)
        } catch (e: PaymentDeclinedException) {
            Payment.failed(request.orderId, memberId, request.amount, request.method, e.message ?: "결제 거절")
        }
        return paymentRepository.save(payment).toResponse()
    }

    fun getMyPayments(memberId: Long, orderId: Long?): List<PaymentResponse> =
        (if (orderId == null) paymentRepository.findAllByMemberIdOrderByIdDesc(memberId)
        else paymentRepository.findAllByMemberIdAndOrderIdOrderByIdDesc(memberId, orderId))
            .map { it.toResponse() }

    fun getMyPayment(memberId: Long, paymentId: Long): PaymentResponse = findMyPayment(memberId, paymentId).toResponse()

    /** 결제 취소(환불): PG 취소 후 상태 변경 */
    @Transactional
    fun cancel(memberId: Long, paymentId: Long): PaymentResponse {
        val payment = findMyPayment(memberId, paymentId)
        check(payment.status == PaymentStatus.APPROVED) { "승인된 결제만 취소할 수 있습니다: 결제 $paymentId (${payment.status})" }
        paymentGateway.cancel(payment.paymentKey!!)
        payment.cancel()
        return payment.toResponse()
    }

    fun getAllPayments(status: PaymentStatus?): List<PaymentResponse> =
        (if (status == null) paymentRepository.findAllByOrderByIdDesc() else paymentRepository.findAllByStatusOrderByIdDesc(status))
            .map { it.toResponse() }

    private fun findMyPayment(memberId: Long, paymentId: Long): Payment =
        paymentRepository.findByIdAndMemberId(paymentId, memberId)
            ?: throw EntityNotFoundException("해당 ID의 결제를 찾을 수 없습니다: $paymentId")
}
