package com.example.order.api

import com.example.order.domain.Order
import com.example.order.domain.OrderItem
import com.example.order.domain.OrderLine
import com.example.order.domain.OrderStatus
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
)

data class OrderItemResponse(
    val productId: Long,
    val productName: String,
    val unitPrice: Long,
    val quantity: Int,
    val amount: Long,
)

fun OrderItemRequest.toLine() = OrderLine(productId, productName, unitPrice, quantity)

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
)

fun OrderItem.toResponse() = OrderItemResponse(productId, productName, unitPrice, quantity, amount)
