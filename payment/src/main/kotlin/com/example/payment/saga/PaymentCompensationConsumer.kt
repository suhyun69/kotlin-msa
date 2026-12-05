package com.example.payment.saga

import com.example.payment.service.PaymentService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * SAGA 보상 트랜잭션: 재고 차감 실패 → 이미 승인한 결제를 취소(환불)한다. (wikidocs 10.04, 코레오그래피)
 * 누가 시키지 않는다: 실패 이벤트를 보고 payment 가 스스로 자기 로컬 트랜잭션을 되돌린다.
 */
@Component
class PaymentCompensationConsumer(
    private val paymentService: PaymentService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(
        topics = [SagaTopics.STOCK_DECREASE_FAILED],
        groupId = "payment-compensation-group",
        properties = ["auto.offset.reset=earliest"],
    )
    fun handleStockDecreaseFailed(event: StockDecreaseFailedEvent) {
        log.info("StockDecreaseFailedEvent received. Starting payment refund for orderId: {} ({})", event.orderId, event.reason)
        // 예외는 잡지 않는다: 에러 핸들러가 재시도 → DLT (삼키면 환불이 조용히 빠진다)
        paymentService.refundForOrder(event.orderId)
    }
}

object SagaTopics {
    const val STOCK_DECREASE_FAILED = "ecommerce.stock.decrease.failed"
}
