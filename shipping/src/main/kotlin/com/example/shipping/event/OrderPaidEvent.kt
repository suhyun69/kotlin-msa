package com.example.shipping.event

/**
 * 주문 서비스가 발행하는 "주문 결제 완료" 이벤트 (토픽: ecommerce.orders.paid)
 * order 의 OrderPaidEvent 와 필드 이름·타입이 같아야 하는 "API 계약" (JSON 으로 주고받음)
 * 공유 라이브러리를 두지 않고 각 서비스가 자기 클래스로 정의한다.
 */
data class OrderPaidEvent(
    val orderId: Long,
    val memberId: Long,
    val totalAmount: Long,
    val orderLines: List<OrderLineItem>,
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
) {
    data class OrderLineItem(
        val productId: Long,
        val quantity: Int,
    )
}
