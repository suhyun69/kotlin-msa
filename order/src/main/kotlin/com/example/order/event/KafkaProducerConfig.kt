package com.example.order.event

import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.boot.kafka.autoconfigure.KafkaProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.serializer.JacksonJsonSerializer
import tools.jackson.databind.json.JsonMapper

/**
 * 주문 이벤트 발행용 Spring Kafka 설정 (wikidocs 08.04, 09.04 에서 생성·상태 변경 이벤트 추가)
 *
 * 책은 직렬화기·acks 를 spring.kafka.producer.* (yml)에 적지만, 여기서는 코드로 이 템플릿에만 적용한다.
 * Spring Cloud Bus 의 Kafka 바인더도 spring.kafka.producer.* 를 그대로 가져다 쓰기 때문에
 * value-serializer 를 JSON 으로 바꾸면 Bus 메시지(byte[])까지 JSON 으로 직렬화되어 깨진다.
 * (브로커 주소 spring.kafka.bootstrap-servers 는 공통이라 config-repo/application.yml 에 둔다)
 */
@Configuration
class KafkaProducerConfig {

    @Bean
    fun orderEventKafkaTemplate(
        kafkaProperties: KafkaProperties,
        jsonMapper: JsonMapper, // 스프링이 구성한 JsonMapper (코틀린 모듈 포함)
    ): KafkaTemplate<String, Any> { // 값: 주문 이벤트들 (OrderPaidEvent, OrderCreatedEvent, OrderStatusChangedEvent)
        val config = kafkaProperties.buildProducerProperties() + mapOf(
            // 모든 복제본(ISR)에 기록돼야 성공 (Kafka 3.0+ 기본값이지만 의도를 드러내려고 명시)
            ProducerConfig.ACKS_CONFIG to "all",
            // 재전송으로 인한 중복 기록 방지 (acks=all 과 함께 기본값)
            ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG to true,
        )
        val producerFactory = DefaultKafkaProducerFactory(
            config,
            StringSerializer(), // 키: orderId 문자열
            // 값: JSON. noTypeInfo() = __TypeId__ 헤더(com.example.order... 클래스 이름)를 붙이지 않는다.
            // 구독자는 자기 패키지의 클래스로 받으므로 발행자의 클래스 이름은 필요 없고, 내부 구현만 노출된다.
            JacksonJsonSerializer<Any>(jsonMapper).noTypeInfo(),
        )
        return KafkaTemplate(producerFactory)
    }

    /**
     * 토픽은 발행하는 쪽(order)이 소유하고 만든다. (KafkaAdmin 이 기동 시 없으면 생성, 파티션이 적으면 늘림)
     * 파티션 3개: 컨슈머 그룹 안에서 최대 3개 인스턴스(스레드)가 나눠 처리할 수 있다.
     * 같은 키(orderId)는 항상 같은 파티션 → 한 주문의 이벤트는 순서가 보장된다.
     */
    @Bean
    fun orderPaidTopic(): NewTopic = orderTopic(OrderTopics.PAID)

    @Bean
    fun orderCreatedTopic(): NewTopic = orderTopic(OrderTopics.CREATED)

    @Bean
    fun orderStatusChangedTopic(): NewTopic = orderTopic(OrderTopics.STATUS_CHANGED)

    private fun orderTopic(name: String): NewTopic = TopicBuilder.name(name)
        .partitions(3)
        .replicas(1) // 로컬 브로커 1대. 운영에서는 3 이상
        .build()
}
