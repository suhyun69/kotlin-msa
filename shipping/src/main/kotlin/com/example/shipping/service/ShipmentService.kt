package com.example.shipping.service

import com.example.shipping.api.CreateShipmentRequest
import com.example.shipping.api.ShipRequest
import com.example.shipping.api.ShipmentResponse
import com.example.shipping.api.toEntity
import com.example.shipping.api.toResponse
import com.example.shipping.domain.Shipment
import com.example.shipping.domain.ShipmentRepository
import com.example.shipping.domain.ShipmentStatus
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class ShipmentService(
    private val shipmentRepository: ShipmentRepository,
) {
    // ---- 고객 ----

    /** 내 배송 목록. 주문 ID 를 주면 해당 주문의 배송만 */
    fun getMyShipments(memberId: Long, orderId: Long?): List<ShipmentResponse> =
        if (orderId == null) shipmentRepository.findAllByMemberIdOrderByIdDesc(memberId).map { it.toResponse() }
        else listOfNotNull(shipmentRepository.findByOrderIdAndMemberId(orderId, memberId)?.toResponse())

    fun getMyShipment(memberId: Long, shipmentId: Long): ShipmentResponse =
        (shipmentRepository.findByIdAndMemberId(shipmentId, memberId) ?: throw notFound(shipmentId)).toResponse()

    // ---- 관리자 ----

    /** 배송 생성 (주문당 하나, 이미 있으면 IllegalStateException → 409) */
    @Transactional
    fun createShipment(request: CreateShipmentRequest): ShipmentResponse {
        check(!shipmentRepository.existsByOrderId(request.orderId)) { "이미 배송이 생성된 주문입니다: ${request.orderId}" }
        return shipmentRepository.save(request.toEntity()).toResponse()
    }

    fun getAllShipments(status: ShipmentStatus?): List<ShipmentResponse> =
        (if (status == null) shipmentRepository.findAllByOrderByIdDesc() else shipmentRepository.findAllByStatusOrderByIdDesc(status))
            .map { it.toResponse() }

    @Transactional
    fun ship(shipmentId: Long, request: ShipRequest): ShipmentResponse =
        findShipment(shipmentId).apply { ship(request.carrier, request.trackingNumber) }.toResponse()

    @Transactional
    fun deliver(shipmentId: Long): ShipmentResponse = findShipment(shipmentId).apply { deliver() }.toResponse()

    @Transactional
    fun cancel(shipmentId: Long): ShipmentResponse = findShipment(shipmentId).apply { cancel() }.toResponse()

    private fun findShipment(shipmentId: Long): Shipment =
        shipmentRepository.findById(shipmentId).orElseThrow { notFound(shipmentId) }

    private fun notFound(shipmentId: Long) = EntityNotFoundException("해당 ID의 배송을 찾을 수 없습니다: $shipmentId")
}
