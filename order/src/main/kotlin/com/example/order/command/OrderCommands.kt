package com.example.order.command

import com.example.order.domain.OrderLine
import com.example.order.domain.OrderStatus

// 상태를 바꾸려는 '의도'를 담은 명령 객체 (wikidocs 09.02, CQRS 의 Command 쪽)
// 로직 없이 데이터만 담는다. HTTP 요청(api 의 *Request)과 분리해, 서비스(Command Handler)가 웹 계층에 의존하지 않게 한다.
// 누가 요청했는지(memberId)도 명령에 담는다: 내 주문인지는 핸들러가 확인한다.

/** 주문 생성 */
data class CreateOrderCommand(
    val memberId: Long,
    val lines: List<OrderLine>,
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
)

/** 배송지 변경 (받는 사람·연락처·주소를 통째로 바꾼다) */
data class UpdateShippingInfoCommand(
    val orderId: Long,
    val memberId: Long,
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
)

/** 고객 주문 취소 */
data class CancelOrderCommand(
    val orderId: Long,
    val memberId: Long,
)

/** 관리자 상태 변경 (결제·배송 연동 전까지 수동 진행용) */
data class ChangeOrderStatusCommand(
    val orderId: Long,
    val status: OrderStatus,
)
