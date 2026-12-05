package com.example.product.saga

// 주문 SAGA 이벤트 (wikidocs 10.05). 각 서비스가 필요한 필드만 자기 클래스로 정의한다 (JSON 으로 주고받음)

/** 받음: payment 의 결제 승인 이벤트 (필요한 필드만) */
data class PaymentCompletedEvent(
    val orderId: Long,
    val memberId: Long,
    val orderLines: List<OrderLineItem>,
)

data class OrderLineItem(
    val productId: Long,
    val quantity: Int,
)

/** 보냄: 재고 차감 성공 → order 가 주문을 확정한다 */
data class StockDecreasedEvent(
    val orderId: Long,
    val memberId: Long,
)

/** 보냄: 재고 차감 실패 → payment 는 환불, order 는 주문 취소 (보상, 10.04) */
data class StockDecreaseFailedEvent(
    val orderId: Long,
    val memberId: Long,
    val reason: String,
    val orderLines: List<OrderLineItem>,
)
