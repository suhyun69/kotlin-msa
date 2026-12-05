package com.example.order.event

import org.apache.kafka.clients.admin.NewTopic
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

/**
 * order 가 발행하는 토픽 (08.04, 09.04). 발행은 Debezium 이 하지만(11.04) 토픽은 계속 order 가 소유하고 만든다.
 * (KafkaAdmin 이 기동 시 없으면 생성, 파티션이 적으면 늘림)
 * 파티션 3개: 컨슈머 그룹 안에서 최대 3개 인스턴스(스레드)가 나눠 처리할 수 있다.
 * 같은 키(orderId)는 항상 같은 파티션 → 한 주문의 이벤트는 순서가 보장된다.
 */
@Configuration
class KafkaTopicConfig {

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
