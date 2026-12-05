package com.example.order.event

import com.example.order.domain.Order
import com.example.order.domain.OrderStatus
import java.time.LocalDateTime

/**
 * "주문 상태 변경" 이벤트 (토픽: ecommerce.orders.status-changed, wikidocs 09.04)
 * 책의 OrderCancelledEvent 를 일반화: 취소뿐 아니라 결제·배송 시작·배송 완료도 읽기 모델에 반영해야 한다.
 */
data class OrderStatusChangedEvent(
    val orderId: Long,
    val status: OrderStatus,
    val changedAt: LocalDateTime,
) {
    companion object {
        fun from(order: Order) = OrderStatusChangedEvent(order.id!!, order.status, LocalDateTime.now())
    }
}
