package com.example.order.event

import com.example.order.domain.Order
import java.time.LocalDateTime

/**
 * "주문 생성" 이벤트 (토픽: ecommerce.orders.created, wikidocs 09.04)
 * 읽기 모델을 만드는 데 필요한 값을 모두 담는다. 상품명은 주문 시점 스냅숏이라 product 를 다시 부를 필요가 없다.
 */
data class OrderCreatedEvent(
    val orderId: Long,
    val memberId: Long,
    val totalAmount: Long,
    val orderLines: List<OrderLineItem>,
    val orderedAt: LocalDateTime,
) {
    data class OrderLineItem(
        val productId: Long,
        val productName: String,
        val quantity: Int,
    )

    companion object {
        fun from(order: Order) = OrderCreatedEvent(
            orderId = order.id!!,
            memberId = order.memberId,
            totalAmount = order.totalAmount,
            orderLines = order.items.map { OrderLineItem(it.productId, it.productName, it.quantity) },
            orderedAt = order.createdAt!!,
        )
    }
}
