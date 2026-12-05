package com.example.shipping.event

import com.example.shipping.service.ShipmentService
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Spring Cloud Stream 함수형 모델의 이벤트 소비자.
 *
 * 함수 Bean 만 등록하면, 어떤 토픽에 연결할지는 설정(config-repo/shipping-service.yml)이 정한다.
 *   spring.cloud.function.definition: onOrderPaid
 *   spring.cloud.stream.bindings.onOrderPaid-in-0.destination: ecommerce.orders.paid
 * → 이 코드에는 Kafka 에 대한 지식이 전혀 없다. (바인더 의존성·설정만 바꾸면 RabbitMQ 등으로 교체 가능)
 */
@Configuration
class ShippingEventConsumer(
    private val shipmentService: ShipmentService, // 비즈니스 로직은 서비스 계층에 위임
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 결제 완료 이벤트를 받아 배송을 시작(READY)한다. Bean 이름(onOrderPaid)이 바인딩 이름의 앞부분이 된다. */
    @Bean
    fun onOrderPaid(): (OrderPaidEvent) -> Unit = { event ->
        log.info(">> Received OrderPaidEvent: {}", event)
        try {
            shipmentService.startShipping(event)
        } catch (e: Exception) {
            log.error("Failed to process shipping for orderId: ${event.orderId}", e)
            // 예외를 다시 던져야 바인더의 재시도 → DLQ 가 동작한다 (삼키면 메시지가 '처리됨'으로 커밋되어 유실)
            throw e
        }
    }
}
