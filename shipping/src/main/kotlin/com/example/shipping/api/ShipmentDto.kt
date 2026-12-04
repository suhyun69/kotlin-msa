package com.example.shipping.api

import com.example.shipping.domain.Shipment
import com.example.shipping.domain.ShipmentStatus
import java.time.LocalDateTime

// 배송 생성 (관리자). 주문 정보는 지금은 요청으로 받고, 07장에서 주문 결제 이벤트로 자동 생성한다.
data class CreateShipmentRequest(
    val orderId: Long,
    val memberId: Long,
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
)

data class ShipRequest(
    val carrier: String,
    val trackingNumber: String,
)

data class ShipmentResponse(
    val id: Long,
    val orderId: Long,
    val memberId: Long,
    val status: ShipmentStatus,
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
    val carrier: String?,
    val trackingNumber: String?,
    val shippedAt: LocalDateTime?,
    val deliveredAt: LocalDateTime?,
    val createdAt: LocalDateTime?,
)

fun CreateShipmentRequest.toEntity() = Shipment(orderId, memberId, receiverName, receiverPhone, address)

fun Shipment.toResponse() = ShipmentResponse(
    id = id!!,
    orderId = orderId,
    memberId = memberId,
    status = status,
    receiverName = receiverName,
    receiverPhone = receiverPhone,
    address = address,
    carrier = carrier,
    trackingNumber = trackingNumber,
    shippedAt = shippedAt,
    deliveredAt = deliveredAt,
    createdAt = createdAt,
)
