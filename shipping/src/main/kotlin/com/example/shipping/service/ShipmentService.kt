package com.example.shipping.service

import com.example.shipping.api.CreateShipmentRequest
import com.example.shipping.api.ShipRequest
import com.example.shipping.api.ShipmentResponse
import com.example.shipping.api.toEntity
import com.example.shipping.api.toResponse
import com.example.shipping.domain.Shipment
import com.example.shipping.domain.ShipmentRepository
import com.example.shipping.domain.ShipmentStatus
import com.example.shipping.event.OrderPaidEvent
import jakarta.persistence.EntityNotFoundException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class ShipmentService(
    private val shipmentRepository: ShipmentRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // ---- 고객 ----

    /** 내 배송 목록. 주문 ID 를 주면 해당 주문의 배송만 */
    fun getMyShipments(memberId: Long, orderId: Long?): List<ShipmentResponse> =
        if (orderId == null) shipmentRepository.findAllByMemberIdOrderByIdDesc(memberId).map { it.toResponse() }
        else listOfNotNull(shipmentRepository.findByOrderIdAndMemberId(orderId, memberId)?.toResponse())

    fun getMyShipment(memberId: Long, shipmentId: Long): ShipmentResponse =
        (shipmentRepository.findByIdAndMemberId(shipmentId, memberId) ?: throw notFound(shipmentId)).toResponse()

    // ---- 이벤트 ----

    /**
     * 결제 완료 이벤트로 배송 시작 (07.05). 이벤트에 받는 사람 정보가 있어 order 를 다시 호출하지 않는다.
     *
     * 멱등성: Kafka 는 "최소 한 번" 전달이라 같은 이벤트가 다시 올 수 있다(재시도, 리밸런싱).
     * 이미 배송이 있으면 건너뛴다. (동시에 들어와도 DB 의 order_id 유니크 제약이 두 번째 저장을 막고,
     * 그 실패는 재시도 때 여기서 '이미 있음'으로 끝난다)
     */
    @Transactional
    fun startShipping(event: OrderPaidEvent) {
        if (shipmentRepository.existsByOrderId(event.orderId)) {
            log.warn("Shipping process for orderId {} already started.", event.orderId)
            return
        }
        val shipment = Shipment(
            orderId = event.orderId,
            memberId = event.memberId,
            receiverName = event.receiverName,
            receiverPhone = event.receiverPhone,
            address = event.address,
        )
        shipmentRepository.save(shipment)
        log.atInfo().addKeyValue("orderId", event.orderId).addKeyValue("memberId", event.memberId)
            .log("Shipment created for orderId: {}", event.orderId)
    }

    // ---- 관리자 ----

    /** 배송 수동 생성 (이벤트를 놓쳤을 때 등). 주문당 하나, 이미 있으면 IllegalStateException → 409 */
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
