package com.example.order.saga

/**
 * "재고 차감 실패" 이벤트 (토픽: ecommerce.stock.decrease.failed, wikidocs 10.04)
 * product 가 SAGA 의 재고 차감 단계에서 실패하면 발행한다 (10.05). 보상 트랜잭션을 시작하는 신호.
 * order 는 이 주문을 취소한다. 필요한 필드만 자기 클래스로 받는다.
 */
data class StockDecreaseFailedEvent(
    val orderId: Long,
    val reason: String, // 실패 사유 → 주문의 취소 사유로 남김
)
