package com.example.payment.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.time.LocalDateTime

class PaymentTest : DescribeSpec({

    val now = LocalDateTime.of(2026, 1, 1, 12, 0)

    describe("결제 생성") {
        it("승인된 결제는 거래 키와 승인 시각을 가진다") {
            val payment = Payment.approved(1, 7, 10_000, PaymentMethod.CARD, "key-1", now)
            payment.status shouldBe PaymentStatus.APPROVED
            payment.paymentKey shouldBe "key-1"
            payment.approvedAt shouldBe now
            payment.failureReason shouldBe null
        }

        it("실패한 결제는 사유만 남긴다") {
            val payment = Payment.failed(1, 7, 10_000, PaymentMethod.CARD, "한도 초과")
            payment.status shouldBe PaymentStatus.FAILED
            payment.failureReason shouldBe "한도 초과"
            payment.paymentKey shouldBe null
        }
    }

    describe("결제 취소") {
        it("승인된 결제는 취소된다") {
            val payment = Payment.approved(1, 7, 10_000, PaymentMethod.CARD, "key-1", now)
            payment.cancel(now.plusHours(1))
            payment.status shouldBe PaymentStatus.CANCELLED
            payment.cancelledAt shouldNotBe null
        }

        it("이미 취소된 결제는 다시 취소할 수 없다") {
            val payment = Payment.approved(1, 7, 10_000, PaymentMethod.CARD, "key-1", now)
            payment.cancel()
            shouldThrow<IllegalStateException> { payment.cancel() }
        }

        it("실패한 결제는 취소할 수 없다") {
            val payment = Payment.failed(1, 7, 10_000, PaymentMethod.CARD, "한도 초과")
            shouldThrow<IllegalStateException> { payment.cancel() }
        }
    }
})
