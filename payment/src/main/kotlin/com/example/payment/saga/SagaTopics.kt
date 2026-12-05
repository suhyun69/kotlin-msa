package com.example.payment.saga

/** 주문 SAGA 토픽 (wikidocs 10.05, 모두 키 = orderId) */
object SagaTopics {
    /** order → (payment): 주문 생성. SAGA 시작 */
    const val ORDER_CREATED = "ecommerce.orders.created"

    /** payment → (product): 결제 승인 */
    const val PAYMENT_COMPLETED = "ecommerce.payments.completed"

    /** payment → (order): 결제 거절 → 주문 취소 (책에 없는 실패 경로) */
    const val PAYMENT_FAILED = "ecommerce.payments.failed"

    /** product → (payment, order): 재고 차감 실패 → 보상 */
    const val STOCK_DECREASE_FAILED = "ecommerce.stock.decrease.failed"
}
