package com.example.order.api

import com.example.order.command.CancelOrderCommand
import com.example.order.command.ChangeOrderStatusCommand
import com.example.order.command.CreateOrderCommand
import com.example.order.command.UpdateShippingInfoCommand
import com.example.order.domain.Order
import com.example.order.domain.OrderItem
import com.example.order.domain.OrderLine
import com.example.order.domain.OrderStatus
import com.example.order.query.OrderSummary
import java.time.LocalDateTime

// 주문 생성 요청. 상품명·단가는 지금은 클라이언트가 상품 조회 결과를 그대로 보낸다 (06장에서 서버가 상품 서비스로 검증)
data class CreateOrderRequest(
    val items: List<OrderItemRequest>,
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
)

data class OrderItemRequest(
    val productId: Long,
    val productName: String,
    val unitPrice: Long,
    val quantity: Int,
)

data class ChangeOrderStatusRequest(val status: OrderStatus)

// 배송지 변경 요청 (결제 전에만 가능)
data class UpdateShippingInfoRequest(
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
)

// 주문 생성 응답: 명령은 결과 데이터 대신 새 주문 ID 만 돌려준다 (상세는 GET /api/v1/orders/{id})
data class CreateOrderResponse(val id: Long)

data class OrderResponse(
    val id: Long,
    val memberId: Long,
    val status: OrderStatus,
    val totalAmount: Long,
    val items: List<OrderItemResponse>,
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
    val orderedAt: LocalDateTime?,
    val cancelReason: String?, // SAGA 보상으로 취소된 경우의 사유
)

// 주문 목록 응답 (읽기 모델 OrderSummary 그대로). 항목·배송지는 상세 조회(GET /api/v1/orders/{id})에서
data class OrderSummaryResponse(
    val id: Long,
    val productName: String, // 대표 상품명
    val itemCount: Int, // 화면에서 "키보드 외 1건" 으로 표시
    val totalAmount: Long,
    val status: OrderStatus,
    val orderedAt: LocalDateTime,
)

data class OrderItemResponse(
    val productId: Long,
    val productName: String,
    val unitPrice: Long,
    val quantity: Int,
    val amount: Long,
)

fun OrderItemRequest.toLine() = OrderLine(productId, productName, unitPrice, quantity)

// --- HTTP 요청 → 명령 (요청자 정보는 헤더·경로에서 받아 합친다) ---

fun CreateOrderRequest.toCommand(memberId: Long) = CreateOrderCommand(
    memberId = memberId,
    lines = items.map { it.toLine() },
    receiverName = receiverName,
    receiverPhone = receiverPhone,
    address = address,
)

fun UpdateShippingInfoRequest.toCommand(orderId: Long, memberId: Long) =
    UpdateShippingInfoCommand(orderId, memberId, receiverName, receiverPhone, address)

fun ChangeOrderStatusRequest.toCommand(orderId: Long) = ChangeOrderStatusCommand(orderId, status)

fun cancelOrderCommand(orderId: Long, memberId: Long) = CancelOrderCommand(orderId, memberId)

fun Order.toResponse() = OrderResponse(
    id = id!!,
    memberId = memberId,
    status = status,
    totalAmount = totalAmount,
    items = items.map { it.toResponse() },
    receiverName = receiverName,
    receiverPhone = receiverPhone,
    address = address,
    orderedAt = createdAt,
    cancelReason = cancelReason,
)

fun OrderSummary.toResponse() = OrderSummaryResponse(orderId, productName, itemCount, totalAmount, status, orderedAt)

fun OrderItem.toResponse() = OrderItemResponse(productId, productName, unitPrice, quantity, amount)
