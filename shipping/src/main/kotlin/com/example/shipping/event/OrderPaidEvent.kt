package com.example.shipping.event

/**
 * 주문 서비스가 발행하는 "주문 결제 완료" 이벤트 (토픽: ecommerce.orders.paid)
 * 서비스 간 공통 모듈을 두지 않고, 구독하는 쪽이 필요한 필드만 자기 클래스로 정의한다. (JSON 으로 주고받음)
 */
data class OrderPaidEvent(
    val orderId: Long,
    val memberId: Long,
)
