package com.example.product.saga

/** 주문 SAGA 토픽 (wikidocs 10.05, 모두 키 = orderId) */
object SagaTopics {
    /** payment → (product): 결제 승인 → 재고 차감 */
    const val PAYMENT_COMPLETED = "ecommerce.payments.completed"

    /** product → (order): 재고 차감 성공 → 주문 확정 */
    const val STOCK_DECREASED = "ecommerce.stock.decreased"

    /** product → (payment, order): 재고 차감 실패 → 결제 취소·주문 취소 (10.04 보상) */
    const val STOCK_DECREASE_FAILED = "ecommerce.stock.decrease.failed"
}
