package com.example.order.event

import com.example.order.outbox.Outbox
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * 주문 이벤트를 발신함(outbox)에 기록한다. (07.04 → 08.04 KafkaTemplate 직접 발행 → 11.04 트랜잭셔널 아웃박스)
 *
 * OrderService(Command Handler)는 스프링 내부 이벤트만 던진다. 여기서는 그 이벤트를 **같은 트랜잭션 안에서**
 * (@EventListener 는 publishEvent 를 부른 스레드·트랜잭션에서 바로 실행) outbox 테이블에 넣는다.
 * 실제 Kafka 발행은 Debezium 이 커밋된 outbox 행을 읽어서 한다. (키 = orderId, 토픽 = OrderTopics)
 *
 * 전에는 커밋 후(AFTER_COMMIT) KafkaTemplate 으로 보냈는데, 그 사이에 앱이 죽거나 브로커가 응답하지 않으면 이벤트가 사라졌다.
 * 이제 주문이 커밋되면 이벤트도 반드시 커밋되어 있고, 롤백되면 둘 다 없다.
 */
@Component
class OrderEventRecorder(
    private val outbox: Outbox,
) {
    @EventListener
    fun on(event: OrderPaidEvent) = outbox.put(OrderTopics.PAID, event.orderId, event)

    @EventListener
    fun on(event: OrderCreatedEvent) = outbox.put(OrderTopics.CREATED, event.orderId, event)

    @EventListener
    fun on(event: OrderStatusChangedEvent) = outbox.put(OrderTopics.STATUS_CHANGED, event.orderId, event)
}
