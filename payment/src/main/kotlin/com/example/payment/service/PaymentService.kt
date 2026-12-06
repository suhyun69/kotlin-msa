package com.example.payment.service

import com.example.payment.api.PaymentRequest
import com.example.payment.api.PaymentResponse
import com.example.payment.api.toResponse
import com.example.payment.domain.Payment
import com.example.payment.domain.PaymentRepository
import com.example.payment.domain.PaymentMethod
import com.example.payment.domain.PaymentStatus
import com.example.payment.saga.OrderCreatedEvent
import com.example.payment.saga.PaymentCompletedEvent
import com.example.payment.saga.PaymentFailedEvent
import com.example.payment.gateway.PaymentDeclinedException
import com.example.payment.gateway.PaymentGateway
import jakarta.persistence.EntityNotFoundException
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class PaymentService(
    private val paymentRepository: PaymentRepository,
    private val paymentGateway: PaymentGateway,
    private val eventPublisher: ApplicationEventPublisher, // SAGA 이벤트 → 같은 트랜잭션으로 outbox 기록 (11.04)
) {
    private val log = LoggerFactory.getLogger(javaClass)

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

    /**
     * 주문 SAGA 2단계: 주문 생성 이벤트로 결제한다. (wikidocs 10.05)
     * 승인 → PaymentCompletedEvent (product 가 재고 차감), 거절 → PaymentFailedEvent (order 가 주문 취소)
     *
     * 결제 수단은 주문에 없어 카드(CARD)로 가정한다. (모의 PG: 한도 1,000만 원 초과 시 거절)
     * 멱등성: 이 주문의 결제 기록(승인·실패)이 이미 있으면 같은 이벤트가 다시 온 것이므로 건너뛴다.
     */
    @Transactional
    fun payForOrder(event: OrderCreatedEvent) {
        if (paymentRepository.existsByOrderId(event.orderId)) {
            log.warn("Payment for orderId {} already processed. Skipping.", event.orderId)
            return
        }
        val method = PaymentMethod.CARD
        try {
            val paymentKey = paymentGateway.approve(event.orderId, event.totalAmount, method)
            paymentRepository.save(Payment.approved(event.orderId, event.memberId, event.totalAmount, method, paymentKey))
            eventPublisher.publishEvent(PaymentCompletedEvent(event.orderId, event.memberId, event.totalAmount, event.orderLines))
            // 구조화된 로그 (17.01): 메시지는 사람용, addKeyValue 는 JSON 필드 (orderId 등 이름은 모든 서비스에서 같게)
            log.atInfo().addKeyValue("orderId", event.orderId).addKeyValue("memberId", event.memberId)
                .addKeyValue("amount", event.totalAmount).log("Payment approved for orderId: {}", event.orderId)
        } catch (e: PaymentDeclinedException) {
            val reason = e.message ?: "결제 거절"
            paymentRepository.save(Payment.failed(event.orderId, event.memberId, event.totalAmount, method, reason))
            eventPublisher.publishEvent(PaymentFailedEvent(event.orderId, event.memberId, reason))
            log.atWarn().addKeyValue("orderId", event.orderId).addKeyValue("memberId", event.memberId)
                .addKeyValue("amount", event.totalAmount).addKeyValue("reason", reason)
                .log("Payment declined for orderId: {} ({})", event.orderId, reason)
        }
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

    /**
     * SAGA 보상: 주문의 승인된 결제를 취소(환불)한다. (wikidocs 10.04)
     *
     * 멱등성: 같은 실패 이벤트가 여러 번 와도(최소 한 번 전달) 환불은 한 번만.
     * - 승인된 결제가 있으면 → PG 취소 + CANCELLED
     * - 이미 취소된 결제만 있으면 → 이미 환불됨, 건너뜀
     * - 결제가 아예 없으면 → 결제 완료 뒤에만 오는 이벤트라 이상 상황. 예외 → 재시도 후 DLT 로 남겨 확인
     */
    @Transactional
    fun refundForOrder(orderId: Long) {
        val payment = paymentRepository.findByOrderIdAndStatus(orderId, PaymentStatus.APPROVED)
        if (payment == null) {
            if (paymentRepository.existsByOrderIdAndStatus(orderId, PaymentStatus.CANCELLED)) {
                log.warn("이미 환불 처리된 주문입니다: {}", orderId)
                return
            }
            throw EntityNotFoundException("환불할 결제를 찾을 수 없습니다: 주문 $orderId")
        }
        paymentGateway.cancel(payment.paymentKey!!) // 외부 PG 환불 요청
        payment.cancel()
        log.atInfo().addKeyValue("orderId", orderId).log("Payment refunded successfully for orderId: {}", orderId)
    }

    fun getAllPayments(status: PaymentStatus?): List<PaymentResponse> =
        (if (status == null) paymentRepository.findAllByOrderByIdDesc() else paymentRepository.findAllByStatusOrderByIdDesc(status))
            .map { it.toResponse() }

    private fun findMyPayment(memberId: Long, paymentId: Long): Payment =
        paymentRepository.findByIdAndMemberId(paymentId, memberId)
            ?: throw EntityNotFoundException("해당 ID의 결제를 찾을 수 없습니다: $paymentId")
}
