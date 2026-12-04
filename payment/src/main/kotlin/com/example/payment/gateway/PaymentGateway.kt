package com.example.payment.gateway

import com.example.payment.domain.PaymentMethod
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * 외부 PG(결제 대행사) 연동 추상화. 실제 PG(토스페이먼츠 등) 연동 시 이 인터페이스의 구현만 바꾼다.
 */
interface PaymentGateway {
    /** 결제 승인. 성공 시 거래 키, 거절 시 PaymentDeclinedException */
    fun approve(orderId: Long, amount: Long, method: PaymentMethod): String

    /** 승인된 거래 취소(환불) */
    fun cancel(paymentKey: String)
}

class PaymentDeclinedException(message: String) : RuntimeException(message)

/**
 * 학습용 모의 PG: 즉시 승인한다. 1회 결제 한도(1,000만 원)를 넘으면 거절해 실패 흐름도 확인할 수 있게 한다.
 */
@Component
class MockPaymentGateway : PaymentGateway {

    override fun approve(orderId: Long, amount: Long, method: PaymentMethod): String {
        if (amount > LIMIT) throw PaymentDeclinedException("1회 결제 한도(${LIMIT}원)를 초과했습니다.")
        return "mock_${UUID.randomUUID()}"
    }

    override fun cancel(paymentKey: String) {
        // 모의 PG: 항상 성공
    }

    companion object {
        const val LIMIT = 10_000_000L
    }
}
