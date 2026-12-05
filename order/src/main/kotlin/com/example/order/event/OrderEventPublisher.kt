package com.example.order.event

import org.slf4j.LoggerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 주문 이벤트를 Kafka 로 발행한다. (07.04 → 08.04 KafkaTemplate, 09.04 생성·상태 변경 추가)
 *
 * OrderService(Command Handler)는 스프링 내부 이벤트만 던지고, 실제 전송은 여기서 한다.
 * 트랜잭션 커밋 후(AFTER_COMMIT)에 보낸다: 커밋 전에 보내면 DB 저장이 롤백돼도 이벤트는 이미 나간다.
 * 반대로 커밋 후 발행이 실패하면 이벤트가 유실된다 → 11장 트랜잭셔널 아웃박스 패턴에서 해결
 */
@Component
class OrderEventPublisher(
    private val kafkaTemplate: KafkaTemplate<String, Any>,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun publish(event: OrderPaidEvent) = send(OrderTopics.PAID, event.orderId, event)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun publish(event: OrderCreatedEvent) = send(OrderTopics.CREATED, event.orderId, event)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun publish(event: OrderStatusChangedEvent) = send(OrderTopics.STATUS_CHANGED, event.orderId, event)

    private fun send(topic: String, orderId: Long, event: Any) {
        // 파티셔닝 키 = orderId: 같은 주문의 이벤트는 항상 같은 파티션으로 가서 순서가 지켜진다
        val key = orderId.toString()

        // send 는 비동기(CompletableFuture). 브로커의 응답(acks)은 콜백에서 확인한다
        kafkaTemplate.send(topic, key, event).whenComplete { result, ex ->
            if (ex == null) {
                val metadata = result.recordMetadata
                log.info(
                    "{} sent to {}: key={}, partition={}, offset={}",
                    event.javaClass.simpleName, topic, key, metadata.partition(), metadata.offset(),
                )
            } else {
                log.error("{} NOT sent for orderId {} (이벤트 유실: 11장 아웃박스로 보완 예정)", event.javaClass.simpleName, orderId, ex)
            }
        }
    }
}
