package com.example.payment.saga

import com.example.payment.outbox.Outbox
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * 결제 결과 이벤트를 결제와 같은 트랜잭션으로 발신함(outbox)에 기록한다. (11.04, 발행은 Debezium)
 * 결제는 저장됐는데 이벤트가 사라져 SAGA 가 멈추는 일이 없다.
 */
@Component
class PaymentEventRecorder(
    private val outbox: Outbox,
) {
    @EventListener
    fun on(event: PaymentCompletedEvent) = outbox.put(SagaTopics.PAYMENT_COMPLETED, event.orderId, event)

    @EventListener
    fun on(event: PaymentFailedEvent) = outbox.put(SagaTopics.PAYMENT_FAILED, event.orderId, event)
}
