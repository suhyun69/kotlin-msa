package com.example.product.outbox

import io.micrometer.tracing.Tracer
import io.micrometer.tracing.propagation.Propagator
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/**
 * 이벤트를 Kafka 로 직접 보내지 않고 발신함(outbox 테이블)에 넣는다. (wikidocs 11.04)
 *
 * 반드시 비즈니스 데이터를 바꾸는 트랜잭션 안에서 호출해야 한다 (MANDATORY: 트랜잭션이 없으면 예외).
 * 그래야 "데이터는 저장됐는데 이벤트는 없음" / "이벤트는 나갔는데 데이터는 롤백됨"이 생기지 않는다.
 *
 * 분산 추적 (wikidocs 17.04): 지금 처리 중인 요청·메시지의 추적 컨텍스트를 W3C traceparent 로 함께 저장한다.
 * Debezium 이 이 값을 Kafka 헤더 traceparent 로 싣고, 받는 서비스의 @KafkaListener 가 같은 traceId 로 이어받는다.
 * (KafkaTemplate 으로 직접 보내면 Spring Kafka 가 해 주는 일을, Debezium 이 보내는 아웃박스에서는 직접 한다)
 */
@Component
class Outbox(
    private val outboxEventRepository: OutboxEventRepository,
    private val jsonMapper: JsonMapper, // 스프링이 구성한 JsonMapper (코틀린 모듈, 날짜 형식)
    private val tracer: ObjectProvider<Tracer>,
    private val propagator: ObjectProvider<Propagator>,
) {
    @Transactional(propagation = Propagation.MANDATORY)
    fun put(topic: String, orderId: Long, event: Any) {
        outboxEventRepository.save(
            OutboxEvent(
                aggregateType = "Order",
                aggregateId = orderId.toString(),
                eventType = event.javaClass.simpleName.removeSuffix("Event"),
                topic = topic,
                payload = jsonMapper.writeValueAsString(event),
                traceparent = currentTraceparent(),
            ),
        )
    }

    /** 현재 스팬의 W3C traceparent ("00-{traceId}-{spanId}-01"). 추적 중이 아니면 null */
    private fun currentTraceparent(): String? {
        val context = tracer.ifAvailable?.currentTraceContext()?.context() ?: return null
        val headers = mutableMapOf<String, String>()
        propagator.ifAvailable?.inject(context, headers) { carrier, key, value -> carrier!![key] = value }
        return headers["traceparent"]
    }
}
