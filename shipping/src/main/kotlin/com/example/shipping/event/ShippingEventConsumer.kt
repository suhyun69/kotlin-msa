package com.example.shipping.event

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
class ShippingEventConsumer {

    private val log = LoggerFactory.getLogger(javaClass)

    /** OrderPaidEvent 를 소비하는 Consumer 함수. Bean 이름(onOrderPaid)이 바인딩 이름의 앞부분이 된다. */
    @Bean
    fun onOrderPaid(): (OrderPaidEvent) -> Unit = { event ->
        log.info("OrderPaidEvent received: {}", event)
        // TODO(07.05): 이 이벤트를 기반으로 배송 생성 로직 구현
    }
}
