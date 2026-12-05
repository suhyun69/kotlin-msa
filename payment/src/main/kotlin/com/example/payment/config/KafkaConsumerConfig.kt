package com.example.payment.config

import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.Serializer
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.boot.kafka.autoconfigure.KafkaProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries
import org.springframework.kafka.support.converter.StringJacksonJsonMessageConverter
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer
import tools.jackson.databind.json.JsonMapper

/**
 * @KafkaListener 공통 설정 (order 의 KafkaConsumerConfig 와 같은 방식)
 * 스프링 부트 기본 리스너 팩토리(StringDeserializer)에 Bean 두 개만 더한다:
 * - JSON → 리스너 파라미터 타입 변환 컨버터
 * - 실패 시 0.5초부터 두 배씩 4번 재시도 → <원본 토픽>.dlt
 * spring.kafka.consumer.* 는 건드리지 않는다 (Bus 의 Stream 바인더도 읽기 때문, 08.04)
 */
@Configuration
class KafkaConsumerConfig {

    @Bean
    fun jsonMessageConverter(jsonMapper: JsonMapper) = StringJacksonJsonMessageConverter(jsonMapper)

    @Bean
    fun kafkaErrorHandler(kafkaProperties: KafkaProperties): DefaultErrorHandler {
        // 원본 키·값(byte[] 또는 문자열)을 그대로 옮기는 DLT 전용 템플릿
        val passThrough = {
            DelegatingByTypeSerializer(
                linkedMapOf<Class<*>, Serializer<*>>(
                    ByteArray::class.java to ByteArraySerializer(),
                    String::class.java to StringSerializer(),
                ),
            )
        }
        val dltTemplate = KafkaTemplate<Any, Any>(
            DefaultKafkaProducerFactory(kafkaProperties.buildProducerProperties(), passThrough(), passThrough()),
        )
        val recoverer = DeadLetterPublishingRecoverer(dltTemplate) { record, _ -> TopicPartition(record.topic() + ".dlt", -1) }
        val backOff = ExponentialBackOffWithMaxRetries(4).apply {
            initialInterval = 500
            multiplier = 2.0
        }
        return DefaultErrorHandler(recoverer, backOff)
    }
}
