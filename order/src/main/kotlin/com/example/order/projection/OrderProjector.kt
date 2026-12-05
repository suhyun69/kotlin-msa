package com.example.order.projection

import com.example.order.domain.OrderStatus
import com.example.order.event.OrderCreatedEvent
import com.example.order.event.OrderStatusChangedEvent
import com.example.order.event.OrderTopics
import com.example.order.query.OrderSummary
import com.example.order.query.OrderSummaryRepository
import org.slf4j.LoggerFactory
import org.springframework.data.repository.findByIdOrNull
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * 프로젝터 (wikidocs 09.04): 주문 이벤트를 받아 읽기 모델(order_summaries)을 만들고 고친다.
 *
 * 쓰기 쪽(OrderService)은 이 클래스의 존재를 모른다. 둘은 Kafka 이벤트로만 이어진다.
 * → 쓰기 트랜잭션이 읽기 테이블을 잠그지 않고, 읽기 모델이 늦거나 실패해도 주문 처리는 영향받지 않는다.
 *   대신 목록은 쓰기 직후 잠깐 옛 값을 보일 수 있다 (최종 일관성)
 *
 * 같은 order 서비스 안이지만 일부러 Kafka 를 거친다: 읽기 모델을 다른 서비스·저장소로 옮겨도 이 코드만 옮기면 된다.
 */
@Component
class OrderProjector(
    private val orderSummaryRepository: OrderSummaryRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 주문 생성 → 요약 행 생성. 같은 이벤트가 다시 와도(최소 한 번 전달) 하나만 */
    @KafkaListener(topics = [OrderTopics.CREATED], groupId = GROUP_ID, properties = ["auto.offset.reset=earliest"])
    @Transactional
    fun onOrderCreated(event: OrderCreatedEvent) {
        log.info("Projecting OrderCreatedEvent: orderId={}", event.orderId)
        if (orderSummaryRepository.existsById(event.orderId)) {
            log.warn("OrderSummary for orderId {} already exists. Skipping.", event.orderId)
            return
        }
        orderSummaryRepository.save(
            OrderSummary(
                orderId = event.orderId,
                memberId = event.memberId,
                // 비정규화: 목록에 쓸 값을 미리 계산해 둔다 (책은 여기서 Feign 으로 상품명을 조회하지만, 이벤트에 스냅숏이 있다)
                productName = event.orderLines.first().productName,
                itemCount = event.orderLines.size,
                totalAmount = event.totalAmount,
                status = OrderStatus.CREATED,
                orderedAt = event.orderedAt,
            ),
        )
    }

    /**
     * 상태 변경 → 요약 행의 상태만 바꾼다.
     * 생성 이벤트와 토픽이 달라 순서가 보장되지 않는다: 요약 행이 아직 없으면 예외 → 에러 핸들러가 잠시 뒤 재시도
     * (그사이 생성 이벤트가 처리된다). 끝내 없으면 DLT. (같은 주문의 상태 변경끼리는 같은 파티션이라 순서대로 온다)
     */
    @KafkaListener(topics = [OrderTopics.STATUS_CHANGED], groupId = GROUP_ID, properties = ["auto.offset.reset=earliest"])
    @Transactional
    fun onOrderStatusChanged(event: OrderStatusChangedEvent) {
        log.info("Projecting OrderStatusChangedEvent: orderId={}, status={}", event.orderId, event.status)
        val summary = orderSummaryRepository.findByIdOrNull(event.orderId)
            ?: throw OrderSummaryNotFoundException(event.orderId)
        summary.applyStatus(event.status) // 변경 감지로 UPDATE
    }

    companion object {
        const val GROUP_ID = "order-projection-group"
    }
}

class OrderSummaryNotFoundException(orderId: Long) :
    RuntimeException("OrderSummary for orderId $orderId not found yet (OrderCreatedEvent not projected)")
