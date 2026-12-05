package com.example.payment.saga

/**
 * "재고 차감 실패" 이벤트 (토픽: ecommerce.stock.decrease.failed, wikidocs 10.04)
 * product 가 SAGA 의 재고 차감 단계에서 실패하면 발행한다 (10.05). 보상 트랜잭션을 시작하는 신호.
 * payment 는 이 주문의 결제를 취소(환불)한다. 필요한 필드만 자기 클래스로 받는다.
 */
data class StockDecreaseFailedEvent(
    val orderId: Long,
    val memberId: Long,
    val reason: String, // 실패 사유 (예: 재고 부족)
)
