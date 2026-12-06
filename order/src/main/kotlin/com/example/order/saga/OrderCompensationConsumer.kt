package com.example.order.saga

import com.example.order.service.OrderService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * SAGA 보상 트랜잭션: 재고 차감 실패 → 주문 취소 (wikidocs 10.04, 코레오그래피)
 * payment 도 같은 이벤트를 따로(다른 그룹으로) 받아 결제를 취소한다. 서로를 모른 채 각자 되돌린다.
 */
@Component
class OrderCompensationConsumer(
    private val orderService: OrderService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(
        topics = [SagaTopics.STOCK_DECREASE_FAILED],
        groupId = "order-compensation-group",
        properties = ["auto.offset.reset=earliest"],
    )
    fun handleStockDecreaseFailed(event: StockDecreaseFailedEvent) {
        log.atInfo().addKeyValue("orderId", event.orderId).addKeyValue("reason", event.reason)
            .log("StockDecreaseFailedEvent received. Cancelling order for orderId: {} ({})", event.orderId, event.reason)
        val cancelled = orderService.cancelOrderForSaga(event.orderId, event.reason)
        if (!cancelled) log.warn("Order {} is already cancelled. Skipping.", event.orderId)
    }
}
