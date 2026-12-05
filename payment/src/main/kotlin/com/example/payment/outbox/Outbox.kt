package com.example.payment.outbox

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/**
 * 이벤트를 Kafka 로 직접 보내지 않고 발신함(outbox 테이블)에 넣는다. (wikidocs 11.04)
 *
 * 반드시 비즈니스 데이터를 바꾸는 트랜잭션 안에서 호출해야 한다 (MANDATORY: 트랜잭션이 없으면 예외).
 * 그래야 "데이터는 저장됐는데 이벤트는 없음" / "이벤트는 나갔는데 데이터는 롤백됨"이 생기지 않는다.
 */
@Component
class Outbox(
    private val outboxEventRepository: OutboxEventRepository,
    private val jsonMapper: JsonMapper, // 스프링이 구성한 JsonMapper (코틀린 모듈, 날짜 형식)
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
            ),
        )
    }
}
