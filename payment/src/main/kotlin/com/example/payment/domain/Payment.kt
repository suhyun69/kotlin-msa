package com.example.payment.domain

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDateTime

/**
 * 결제. 주문은 다른 서비스의 데이터이므로 주문 ID 만 가진다.
 * 금액은 지금은 클라이언트가 보낸 값을 그대로 쓰며, 06장에서 주문 서비스의 주문 총액과 비교해 검증한다.
 */
@Entity
@Table(name = "payments")
class Payment private constructor(
    val orderId: Long,
    val memberId: Long,
    val amount: Long,
    @Enumerated(EnumType.STRING)
    val method: PaymentMethod,
) : BaseEntity() {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    @Enumerated(EnumType.STRING)
    var status: PaymentStatus = PaymentStatus.FAILED
        protected set

    /** PG 사가 발급한 거래 키 (승인된 결제만) */
    var paymentKey: String? = null
        protected set

    /** 실패 사유 (실패한 결제만) */
    var failureReason: String? = null
        protected set

    var approvedAt: LocalDateTime? = null
        protected set

    var cancelledAt: LocalDateTime? = null
        protected set

    /** 결제 취소(환불). 승인된 결제만 가능 */
    fun cancel(now: LocalDateTime = LocalDateTime.now()) {
        check(status == PaymentStatus.APPROVED) { "승인된 결제만 취소할 수 있습니다: 결제 $id ($status)" }
        status = PaymentStatus.CANCELLED
        cancelledAt = now
    }

    companion object {
        fun approved(orderId: Long, memberId: Long, amount: Long, method: PaymentMethod, paymentKey: String, now: LocalDateTime = LocalDateTime.now()) =
            Payment(orderId, memberId, amount, method).apply {
                status = PaymentStatus.APPROVED
                this.paymentKey = paymentKey
                approvedAt = now
            }

        fun failed(orderId: Long, memberId: Long, amount: Long, method: PaymentMethod, reason: String) =
            Payment(orderId, memberId, amount, method).apply {
                status = PaymentStatus.FAILED
                failureReason = reason
            }
    }
}

enum class PaymentMethod {
    CARD, // 신용·체크카드
    BANK_TRANSFER, // 계좌이체
    EASY_PAY, // 간편결제
}

enum class PaymentStatus {
    APPROVED, // 승인
    FAILED, // 실패 (PG 거절)
    CANCELLED, // 취소(환불)
}
