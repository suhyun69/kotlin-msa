package com.example.payment.config

import com.example.payment.saga.SagaTopics
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

/** payment 가 발행하는 토픽 (10.05). 발행은 Debezium 이 하지만(11.04) 토픽은 payment 가 만든다 (파티션 3, 키 = orderId) */
@Configuration
class KafkaTopicConfig {

    @Bean
    fun paymentCompletedTopic(): NewTopic = TopicBuilder.name(SagaTopics.PAYMENT_COMPLETED).partitions(3).replicas(1).build()

    @Bean
    fun paymentFailedTopic(): NewTopic = TopicBuilder.name(SagaTopics.PAYMENT_FAILED).partitions(3).replicas(1).build()
}
