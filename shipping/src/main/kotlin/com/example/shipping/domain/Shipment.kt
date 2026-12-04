package com.example.shipping.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDateTime

/**
 * 배송. 주문 하나에 배송 하나. 주문은 다른 서비스의 데이터이므로 주문 ID 만 가진다.
 * 상태: READY(출고 준비) → SHIPPED(발송) → DELIVERED(배송 완료), READY 에서만 CANCELLED 가능
 */
@Entity
@Table(name = "shipments")
class Shipment(
    @Column(unique = true)
    val orderId: Long,
    val memberId: Long,
    val receiverName: String,
    val receiverPhone: String,
    val address: String,
) : BaseEntity() {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    @Enumerated(EnumType.STRING)
    var status: ShipmentStatus = ShipmentStatus.READY
        protected set

    /** 택배사 (발송 시) */
    var carrier: String? = null
        protected set

    /** 운송장 번호 (발송 시) */
    var trackingNumber: String? = null
        protected set

    var shippedAt: LocalDateTime? = null
        protected set

    var deliveredAt: LocalDateTime? = null
        protected set

    init {
        require(receiverName.isNotBlank()) { "받는 사람 이름은 비어 있을 수 없습니다." }
        require(receiverPhone.isNotBlank()) { "받는 사람 연락처는 비어 있을 수 없습니다." }
        require(address.isNotBlank()) { "배송지 주소는 비어 있을 수 없습니다." }
    }

    /** 발송: 택배사·운송장 번호 등록 */
    fun ship(carrier: String, trackingNumber: String, now: LocalDateTime = LocalDateTime.now()) {
        require(carrier.isNotBlank()) { "택배사는 비어 있을 수 없습니다." }
        require(trackingNumber.isNotBlank()) { "운송장 번호는 비어 있을 수 없습니다." }
        check(status == ShipmentStatus.READY) { "출고 준비 중인 배송만 발송할 수 있습니다: 배송 $id ($status)" }
        this.carrier = carrier
        this.trackingNumber = trackingNumber
        status = ShipmentStatus.SHIPPED
        shippedAt = now
    }

    /** 배송 완료 */
    fun deliver(now: LocalDateTime = LocalDateTime.now()) {
        check(status == ShipmentStatus.SHIPPED) { "발송된 배송만 완료 처리할 수 있습니다: 배송 $id ($status)" }
        status = ShipmentStatus.DELIVERED
        deliveredAt = now
    }

    /** 배송 취소: 발송 전(READY)에만 가능 */
    fun cancel() {
        check(status == ShipmentStatus.READY) { "발송 전 배송만 취소할 수 있습니다: 배송 $id ($status)" }
        status = ShipmentStatus.CANCELLED
    }
}

enum class ShipmentStatus {
    READY, // 출고 준비
    SHIPPED, // 발송 (배송 중)
    DELIVERED, // 배송 완료
    CANCELLED, // 취소
}
