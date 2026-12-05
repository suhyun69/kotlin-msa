package com.example.order.event

/** order 가 발행하는 Kafka 토픽 (모두 키 = orderId) */
object OrderTopics {
    /** 결제 완료 (07.04): shipping 이 배송을 만든다 */
    const val PAID = "ecommerce.orders.paid"

    /** 주문 생성 (09.04): 읽기 모델(order_summaries) 행을 만든다 */
    const val CREATED = "ecommerce.orders.created"

    /** 주문 상태 변경 (09.04): 결제·배송·취소 등 모든 전이. 읽기 모델의 상태를 맞춘다 */
    const val STATUS_CHANGED = "ecommerce.orders.status-changed"
}
