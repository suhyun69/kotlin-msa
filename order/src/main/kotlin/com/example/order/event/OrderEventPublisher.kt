package com.example.order.event

import org.slf4j.LoggerFactory
import org.springframework.cloud.stream.function.StreamBridge
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 주문 이벤트를 Kafka 로 발행한다. (07.04)
 *
 * 이벤트 발행은 정해진 주기가 아니라 "결제 완료 시 한 번"이므로 Supplier 함수 대신 StreamBridge 를 쓴다.
 * 바인딩 이름(orderPaidEventProducer-out-0) → 토픽(ecommerce.orders.paid) 연결은 config-repo/order-service.yml
 *
 * 트랜잭션 커밋 후(AFTER_COMMIT)에 보낸다: 커밋 전에 보내면 DB 저장이 롤백돼도 이벤트는 이미 나가
 * "없는 결제 완료 주문"을 shipping 이 처리하게 된다.
 * 반대로 커밋 후 발행이 실패하면 이벤트가 유실된다 → 11장 트랜잭셔널 아웃박스 패턴에서 해결
 */
@Component
class OrderEventPublisher(
    private val streamBridge: StreamBridge,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun publish(event: OrderPaidEvent) {
        // 첫 번째 인자: 설정에 정의한 출력 바인딩 이름, 두 번째 인자: 보낼 이벤트 (JSON 으로 직렬화)
        val sent = streamBridge.send(BINDING, event)
        if (sent) {
            log.info("OrderPaidEvent sent for orderId {}", event.orderId)
        } else {
            log.error("OrderPaidEvent NOT sent for orderId {} (이벤트 유실: 11장 아웃박스로 보완 예정)", event.orderId)
        }
    }

    companion object {
        const val BINDING = "orderPaidEventProducer-out-0"
    }
}
