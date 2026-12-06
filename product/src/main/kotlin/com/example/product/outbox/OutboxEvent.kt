package com.example.product.outbox

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDateTime
import java.util.UUID

/**
 * 발신함(outbox)의 이벤트 한 건 (wikidocs 11.04 트랜잭셔널 아웃박스)
 * 비즈니스 데이터와 같은 트랜잭션으로 저장되고, Debezium 이 WAL 에서 이 INSERT 를 읽어 Kafka 로 발행한다.
 * (컬럼 → Kafka: aggregate_id = 키, topic = 토픽, payload = 값, event_type·aggregate_type = 헤더.
 *  traceparent = 헤더(17.04). 설정은 debezium/connectors/product-outbox.json)
 */
@Entity
@Table(name = "outbox")
class OutboxEvent(
    /** 애그리거트 종류. SAGA 이벤트는 모두 주문 단위라 "Order" */
    val aggregateType: String,

    /** 애그리거트 ID = Kafka 키 (orderId → 같은 주문의 이벤트는 같은 파티션, 순서 보장) */
    val aggregateId: String,

    /** 이벤트 종류 (예: OrderCreated). Kafka 헤더 eventType 으로 나간다 */
    val eventType: String,

    /** 보낼 토픽 */
    val topic: String,

    /** 이벤트 JSON (그대로 Kafka 값이 된다) */
    @Column(columnDefinition = "text")
    val payload: String,

    val createdAt: LocalDateTime = LocalDateTime.now(),

    /** 추적 컨텍스트 (W3C traceparent, 17.04). Kafka 헤더 traceparent 로 나간다 */
    val traceparent: String? = null,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    val id: UUID? = null
}
