package com.example.shipping.event

import com.example.shipping.service.ShipmentService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.KafkaHeaders
import org.springframework.messaging.handler.annotation.Header
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.stereotype.Component

/**
 * 결제 완료 이벤트 구독자 (07.03 의 Stream 함수형 소비자 → 08.04 에서 @KafkaListener 로 교체)
 *
 * Stream 과 달리 토픽·그룹을 코드에 직접 적고, 키·파티션·오프셋 같은 Kafka 메타데이터를 헤더로 받을 수 있다.
 * 역직렬화·재시도·DLT 는 KafkaConsumerConfig 의 컨테이너 팩토리가 맡는다.
 */
@Component
class ShippingEventConsumer(
    private val shipmentService: ShipmentService, // 비즈니스 로직은 서비스 계층에 위임
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(
        topics = [TOPIC],
        // Stream 때와 같은 그룹 → 커밋된 오프셋을 이어받아 교체 전후로 메시지를 놓치거나 다시 처리하지 않는다
        groupId = GROUP_ID,
        // 이 그룹의 커밋 오프셋이 없으면(처음 배포) 토픽의 처음부터 읽는다.
        // yml(spring.kafka.consumer.auto-offset-reset)에 두면 Bus 의 익명 그룹까지 옛 리프레시 이벤트를 다시 읽으므로 여기에만 적용
        properties = ["auto.offset.reset=earliest"],
    )
    fun handleOrderPaidEvent(
        @Payload event: OrderPaidEvent, // JSON → OrderPaidEvent (컨테이너 팩토리의 역직렬화기)
        @Header(KafkaHeaders.RECEIVED_KEY, required = false) key: String?, // orderId. 키 없이 보낸 메시지(Stream 시절 등)는 null
        @Header(KafkaHeaders.RECEIVED_PARTITION) partition: Int,
        @Header(KafkaHeaders.OFFSET) offset: Long,
    ) {
        log.info("Received OrderPaidEvent (key={}, partition={}, offset={}): {}", key, partition, offset, event)
        // 예외는 잡지 않는다: 컨테이너의 에러 핸들러가 재시도 → DLT 로 처리 (삼키면 '처리됨'으로 커밋되어 유실)
        shipmentService.startShipping(event)
    }

    companion object {
        const val TOPIC = "ecommerce.orders.paid"
        const val GROUP_ID = "shipping-service-group"
    }
}
