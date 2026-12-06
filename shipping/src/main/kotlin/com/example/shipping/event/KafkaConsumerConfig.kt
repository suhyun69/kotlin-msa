package com.example.shipping.event

import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.kafka.autoconfigure.ConcurrentKafkaListenerContainerFactoryConfigurer
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaConsumerFactoryCustomizer
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer
import org.springframework.boot.kafka.autoconfigure.KafkaProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer
import org.springframework.kafka.support.serializer.JacksonJsonSerializer
import tools.jackson.databind.json.JsonMapper

/**
 * 주문 이벤트 구독용 Spring Kafka 설정 (wikidocs 08.04)
 *
 * 책은 역직렬화기를 spring.kafka.consumer.* (yml)에 적지만, 여기서는 코드로 이 리스너에만 적용한다.
 * Spring Cloud Bus 의 Kafka 바인더도 spring.kafka.consumer.* 를 그대로 가져다 쓰기 때문에
 * value-deserializer 를 JSON 으로 바꾸면 Bus 메시지까지 OrderPaidEvent 로 읽으려다 깨진다.
 */
@Configuration
class KafkaConsumerConfig {

    /**
     * @KafkaListener 가 기본으로 쓰는 컨테이너 팩토리 (Bean 이름이 같으면 스프링 부트 기본 팩토리를 대체)
     * spring.kafka.listener.* 설정(concurrency 등)은 configurer 가 그대로 적용한다.
     */
    @Bean
    fun kafkaListenerContainerFactory(
        configurer: ConcurrentKafkaListenerContainerFactoryConfigurer,
        kafkaProperties: KafkaProperties,
        orderEventErrorHandler: DefaultErrorHandler,
        consumerFactoryCustomizers: ObjectProvider<DefaultKafkaConsumerFactoryCustomizer>,
    ): ConcurrentKafkaListenerContainerFactory<Any, Any> {
        val config = kafkaProperties.buildConsumerProperties() + mapOf(
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            // ErrorHandlingDeserializer 로 JSON 역직렬화기를 감싼다: 깨진 JSON(Poison Pill)이 와도
            // 컨슈머가 같은 메시지에서 무한히 실패하지 않고, 예외를 에러 핸들러에 넘겨 DLT 로 보낸다
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to ErrorHandlingDeserializer::class.java,
            ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS to JacksonJsonDeserializer::class.java,
            // 발행자는 타입 헤더를 붙이지 않으므로(order 의 noTypeInfo) 항상 우리 클래스로 읽는다.
            // (책의 trusted.packages 는 타입 헤더를 믿을 때 필요한 설정. 패키지가 다른 서비스 간에는 동작하지 않는다)
            JacksonJsonDeserializer.VALUE_DEFAULT_TYPE to OrderPaidEvent::class.java.name,
            JacksonJsonDeserializer.USE_TYPE_INFO_HEADERS to false,
        )
        return ConcurrentKafkaListenerContainerFactory<Any, Any>().apply {
            // 직접 만든 팩토리에도 Boot 의 커스터마이저를 적용 → Kafka 컨슈머 메트릭(kafka_consumer_*, 랙 포함, 18.02)
            val consumerFactory = DefaultKafkaConsumerFactory<Any, Any>(config)
            consumerFactoryCustomizers.orderedStream().forEach { it.customize(consumerFactory) }
            configurer.configure(this, consumerFactory)
            setCommonErrorHandler(orderEventErrorHandler)
        }
    }

    /**
     * 처리 실패 시: 1초 → 2초 간격으로 2번 재시도(총 3번 시도) 후 DLT(Dead Letter Topic)로 격리하고 다음 메시지로 넘어간다.
     * 역직렬화 실패(깨진 JSON)는 재시도해도 소용없으므로 바로 DLT 로 보낸다. (DefaultErrorHandler 기본 분류)
     * 07.05 의 Stream 설정(max-attempts 3, back-off 1s x2, enable-dlq)과 같은 동작
     */
    @Bean
    fun orderEventErrorHandler(deadLetterKafkaTemplate: KafkaTemplate<String, Any>): DefaultErrorHandler {
        val recoverer = DeadLetterPublishingRecoverer(deadLetterKafkaTemplate) { record, _ ->
            // 파티션 -1: DLT 파티션은 Kafka 가 정한다 (원본 토픽과 파티션 수가 달라도 됨)
            TopicPartition(record.topic() + DLT_SUFFIX, -1)
        }
        val backOff = ExponentialBackOffWithMaxRetries(2).apply {
            initialInterval = 1000
            multiplier = 2.0
        }
        return DefaultErrorHandler(recoverer, backOff)
    }

    /**
     * DLT 발행용 템플릿. 원본 메시지를 그대로 옮긴다:
     * - 역직렬화 실패 → 값이 원본 byte[] → 그대로
     * - 처리 실패 → 값이 OrderPaidEvent → 다시 JSON
     */
    @Bean
    fun deadLetterKafkaTemplate(
        kafkaProperties: KafkaProperties,
        jsonMapper: JsonMapper,
        producerFactoryCustomizers: ObjectProvider<DefaultKafkaProducerFactoryCustomizer>,
    ): KafkaTemplate<String, Any> {
        val valueSerializer = DelegatingByTypeSerializer(
            linkedMapOf(
                ByteArray::class.java to ByteArraySerializer(),
                Any::class.java to JacksonJsonSerializer<Any>(jsonMapper).noTypeInfo(),
            ),
            true, // 하위 타입도 매칭 (Any → 모든 객체). 위에서부터 순서대로 찾는다
        )
        val producerFactory = DefaultKafkaProducerFactory(kafkaProperties.buildProducerProperties(), StringSerializer(), valueSerializer)
        producerFactoryCustomizers.orderedStream().forEach { it.customize(producerFactory) } // 프로듀서 메트릭 (18.02)
        return KafkaTemplate(producerFactory)
    }

    @Bean
    fun orderPaidDeadLetterTopic(): NewTopic = TopicBuilder.name(ShippingEventConsumer.TOPIC + DLT_SUFFIX)
        .partitions(1)
        .replicas(1)
        .build()

    companion object {
        const val DLT_SUFFIX = ".dlt"
    }
}
