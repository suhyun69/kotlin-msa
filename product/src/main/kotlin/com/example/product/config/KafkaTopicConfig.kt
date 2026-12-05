package com.example.product.config

import com.example.product.saga.SagaTopics
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

/**
 * product 가 발행하는 토픽 (10.05). 발행은 Debezium 이 하지만(11.04) 토픽은 product 가 만든다 (파티션 3, 키 = orderId)
 * 이미 더 적은 파티션으로 있으면 3개로 늘린다
 */
@Configuration
class KafkaTopicConfig {

    @Bean
    fun stockDecreasedTopic(): NewTopic = TopicBuilder.name(SagaTopics.STOCK_DECREASED).partitions(3).replicas(1).build()

    @Bean
    fun stockDecreaseFailedTopic(): NewTopic = TopicBuilder.name(SagaTopics.STOCK_DECREASE_FAILED).partitions(3).replicas(1).build()
}
