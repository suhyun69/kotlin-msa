package com.example.product.saga

import org.slf4j.LoggerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 재고 차감 결과 이벤트를 커밋 후 Kafka 로 보낸다 (order·payment 의 발행기와 같은 방식)
 * 커밋 후 전송이 실패하면 SAGA 가 멈춘다 → 11장 트랜잭셔널 아웃박스
 */
@Component
class StockEventPublisher(
    private val kafkaTemplate: KafkaTemplate<String, Any>,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun publish(event: StockDecreasedEvent) = send(SagaTopics.STOCK_DECREASED, event.orderId, event)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun publish(event: StockDecreaseFailedEvent) = send(SagaTopics.STOCK_DECREASE_FAILED, event.orderId, event)

    private fun send(topic: String, orderId: Long, event: Any) {
        kafkaTemplate.send(topic, orderId.toString(), event).whenComplete { _, ex ->
            if (ex == null) log.info("{} sent to {}: orderId={}", event.javaClass.simpleName, topic, orderId)
            else log.error("{} NOT sent for orderId {} (11장 아웃박스로 보완 예정)", event.javaClass.simpleName, orderId, ex)
        }
    }
}
