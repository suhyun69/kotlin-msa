package com.example.order.saga

/** 주문 SAGA 에서 order 가 받는 토픽 (wikidocs 10.04·10.05, 모두 키 = orderId). 시작 이벤트(orders.created)는 OrderTopics */
object SagaTopics {
    /** product → order: 재고 차감 성공 → 주문 확정 */
    const val STOCK_DECREASED = "ecommerce.stock.decreased"

    /** payment → order: 결제 거절 → 주문 취소 (책에 없는 실패 경로) */
    const val PAYMENT_FAILED = "ecommerce.payments.failed"

    /** product → order(·payment): 재고 차감 실패 → 주문 취소 (보상) */
    const val STOCK_DECREASE_FAILED = "ecommerce.stock.decrease.failed"
}
