package com.example.product.config

import com.example.product.saga.SagaTopics
import org.apache.kafka.clients.admin.NewTopic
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
 * 재고 이벤트 발행 설정 (order·payment 의 KafkaProducerConfig 와 같은 방식: 키 = orderId 문자열, 값 = JSON, 타입 헤더 없음)
 * 직렬화기는 yml(spring.kafka.producer.*)이 아닌 코드로: Bus 의 Stream 바인더에 섞이지 않도록 (08.04)
 */
@Configuration
class KafkaProducerConfig {

    @Bean
    fun stockEventKafkaTemplate(kafkaProperties: KafkaProperties, jsonMapper: JsonMapper): KafkaTemplate<String, Any> =
        KafkaTemplate(
            DefaultKafkaProducerFactory(
                kafkaProperties.buildProducerProperties(),
                StringSerializer(),
                JacksonJsonSerializer<Any>(jsonMapper).noTypeInfo(),
            ),
        )

    // 토픽은 발행하는 쪽이 만든다 (파티션 3, 키 = orderId). 이미 더 적은 파티션으로 있으면 3개로 늘린다
    @Bean
    fun stockDecreasedTopic(): NewTopic = TopicBuilder.name(SagaTopics.STOCK_DECREASED).partitions(3).replicas(1).build()

    @Bean
    fun stockDecreaseFailedTopic(): NewTopic = TopicBuilder.name(SagaTopics.STOCK_DECREASE_FAILED).partitions(3).replicas(1).build()
}
