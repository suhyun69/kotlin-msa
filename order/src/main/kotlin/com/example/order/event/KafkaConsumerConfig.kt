package com.example.order.event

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
 * order 의 @KafkaListener 공통 설정 (프로젝터 09.04, SAGA 보상 10.04)
 * 스프링 부트 기본 리스너 팩토리를 그대로 쓰고 Bean 두 개만 더한다.
 * (부트가 RecordMessageConverter·CommonErrorHandler Bean 을 찾아 기본 팩토리에 끼워 준다)
 *
 * - 값은 부트 기본 StringDeserializer 로 문자열까지만 읽고, 컨버터가 리스너 메서드의 파라미터 타입
 *   (OrderCreatedEvent / OrderStatusChangedEvent)에 맞춰 JSON 을 변환한다 → 리스너마다 다른 이벤트 타입을 받을 수 있다
 * - spring.kafka.consumer.* 를 건드리지 않으므로 Bus(Stream 바인더)에 영향이 없다 (08.04 참고)
 */
@Configuration
class KafkaConsumerConfig {

    @Bean
    fun jsonMessageConverter(jsonMapper: JsonMapper) = StringJacksonJsonMessageConverter(jsonMapper)

    /**
     * 실패 시 0.5초부터 두 배씩 4번 재시도(약 7.5초) → 그래도 안 되면 <원본 토픽>.dlt 로 옮기고 다음 메시지로.
     * 상태 변경이 생성보다 먼저 와서 요약 행이 없는 경우를 재시도로 기다린다.
     */
    @Bean
    fun kafkaErrorHandler(kafkaProperties: KafkaProperties): DefaultErrorHandler {
        // 원본 키·값을 그대로 옮기는 DLT 전용 템플릿.
        // 복구기는 상황에 따라 원본 바이트(byte[]) 또는 역직렬화된 문자열을 넘기므로 둘 다 받는다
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
