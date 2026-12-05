package com.example.payment.saga

// 주문 SAGA 이벤트 (wikidocs 10.05). 각 서비스가 필요한 필드만 자기 클래스로 정의한다 (JSON 으로 주고받음)

/** 받음: order 의 주문 생성 이벤트 (필요한 필드만) */
data class OrderCreatedEvent(
    val orderId: Long,
    val memberId: Long,
    val totalAmount: Long,
    val orderLines: List<OrderLineItem>,
)

data class OrderLineItem(
    val productId: Long,
    val quantity: Int,
)

/** 보냄: 결제 승인 → product 가 재고를 차감한다. 차감할 상품·수량을 그대로 넘긴다 */
data class PaymentCompletedEvent(
    val orderId: Long,
    val memberId: Long,
    val amount: Long,
    val orderLines: List<OrderLineItem>,
)

/** 보냄: 결제 거절 → order 가 주문을 취소한다 */
data class PaymentFailedEvent(
    val orderId: Long,
    val memberId: Long,
    val reason: String,
)
