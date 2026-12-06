package com.example.order.saga

import com.example.order.service.OrderService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 주문 SAGA 의 결과를 받아 주문을 마무리한다 (wikidocs 10.05, 코레오그래피)
 * - 재고 차감 성공 → 주문 확정(PAID) → shipping 이 배송 생성
 * - 결제 거절 → 주문 취소 (재고는 아직 건드리지 않았으므로 되돌릴 것이 없음)
 * 재고 차감 실패는 OrderCompensationConsumer (10.04)
 */
@Component
class OrderSagaConsumer(
    private val orderService: OrderService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(
        topics = [SagaTopics.STOCK_DECREASED],
        groupId = "order-group",
        properties = ["auto.offset.reset=earliest"],
    )
    fun handleStockDecreased(event: StockDecreasedEvent) {
        log.atInfo().addKeyValue("orderId", event.orderId).log("StockDecreasedEvent received. Confirming order for orderId: {}", event.orderId)
        if (!orderService.confirmOrderForSaga(event.orderId)) log.warn("Order {} is already confirmed. Skipping.", event.orderId)
    }

    @KafkaListener(
        topics = [SagaTopics.PAYMENT_FAILED],
        groupId = "order-payment-failed-group",
        properties = ["auto.offset.reset=earliest"],
    )
    fun handlePaymentFailed(event: PaymentFailedEvent) {
        log.atInfo().addKeyValue("orderId", event.orderId).addKeyValue("reason", event.reason)
            .log("PaymentFailedEvent received. Cancelling order for orderId: {} ({})", event.orderId, event.reason)
        if (!orderService.cancelOrderForSaga(event.orderId, event.reason)) log.warn("Order {} is already cancelled. Skipping.", event.orderId)
    }
}
