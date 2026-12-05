package com.example.payment.saga

import com.example.payment.service.PaymentService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 주문 SAGA 2단계: 주문 생성 → 결제 (wikidocs 10.05, 코레오그래피)
 * 결제 결과에 따라 PaymentCompletedEvent(→ product) 또는 PaymentFailedEvent(→ order)를 발행한다.
 */
@Component
class PaymentSagaConsumer(
    private val paymentService: PaymentService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(
        topics = [SagaTopics.ORDER_CREATED],
        groupId = "payment-group",
        // 이미 쌓여 있는 옛 주문 생성 이벤트(09.04 부터 발행)를 처음 배포할 때 결제하지 않도록, 그룹이 처음 생기면 최신부터
        properties = ["auto.offset.reset=latest"],
    )
    fun handleOrderCreated(event: OrderCreatedEvent) {
        log.info("OrderCreatedEvent received. Starting payment for orderId: {}", event.orderId)
        paymentService.payForOrder(event)
    }
}
