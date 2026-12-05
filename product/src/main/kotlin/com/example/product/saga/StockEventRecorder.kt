package com.example.product.saga

import com.example.product.outbox.Outbox
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * 재고 차감 결과 이벤트를 재고 변경과 같은 트랜잭션으로 발신함(outbox)에 기록한다. (11.04, 발행은 Debezium)
 * 재고는 빠졌는데 이벤트가 사라져 주문이 확정되지 않는 일이 없다.
 */
@Component
class StockEventRecorder(
    private val outbox: Outbox,
) {
    @EventListener
    fun on(event: StockDecreasedEvent) = outbox.put(SagaTopics.STOCK_DECREASED, event.orderId, event)

    @EventListener
    fun on(event: StockDecreaseFailedEvent) = outbox.put(SagaTopics.STOCK_DECREASE_FAILED, event.orderId, event)
}
