package com.example.product.saga

import com.example.product.service.StockService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 주문 SAGA 3단계: 결제 완료 → 재고 차감 (wikidocs 10.05, 코레오그래피)
 * 결과에 따라 StockDecreasedEvent(→ order) 또는 StockDecreaseFailedEvent(→ payment, order 보상)를 발행한다.
 */
@Component
class StockSagaConsumer(
    private val stockService: StockService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(
        topics = [SagaTopics.PAYMENT_COMPLETED],
        groupId = "product-group",
        properties = ["auto.offset.reset=earliest"], // 새 토픽이라 처음부터 (그룹이 생기기 전 결제도 놓치지 않음)
    )
    fun handlePaymentCompleted(event: PaymentCompletedEvent) {
        log.info("PaymentCompletedEvent received. Decreasing stock for orderId: {}", event.orderId)
        stockService.decreaseStockForOrder(event)
    }
}
