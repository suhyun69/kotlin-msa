package com.example.order.saga

// 주문 SAGA 에서 order 가 받는 이벤트 (wikidocs 10.05). 필요한 필드만 자기 클래스로 받는다 (JSON)

/** 재고 차감 성공 (product 발행) → 주문 확정 */
data class StockDecreasedEvent(
    val orderId: Long,
)

/** 결제 거절 (payment 발행) → 주문 취소. reason 은 취소 사유로 남김 */
data class PaymentFailedEvent(
    val orderId: Long,
    val reason: String,
)
