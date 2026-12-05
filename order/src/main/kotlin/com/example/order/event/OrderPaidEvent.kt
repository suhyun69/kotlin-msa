package com.example.order.event

import com.example.order.domain.Order

/**
 * "주문 결제 완료" 이벤트 (토픽: ecommerce.orders.paid)
 * 구독하는 쪽(shipping 등)이 order 를 다시 호출하지 않아도 되도록 필요한 정보를 모두 담는다.
 * 구독자는 필요한 필드만 자기 클래스로 정의해 받는다. (JSON)
 */
data class OrderPaidEvent(
    val orderId: Long,
    val memberId: Long,
    val totalAmount: Long,
    val orderLines: List<OrderLineItem>,
    // 배송 생성(07.05)에 필요한 받는 사람 정보
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
) {
    data class OrderLineItem(
        val productId: Long,
        val quantity: Int,
    )

    companion object {
        fun from(order: Order) = OrderPaidEvent(
            orderId = order.id!!,
            memberId = order.memberId,
            totalAmount = order.totalAmount,
            orderLines = order.items.map { OrderLineItem(it.productId, it.quantity) },
            receiverName = order.receiverName,
            receiverPhone = order.receiverPhone,
            address = order.address,
        )
    }
}
