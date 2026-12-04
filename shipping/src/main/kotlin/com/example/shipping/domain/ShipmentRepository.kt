package com.example.shipping.domain

import org.springframework.data.jpa.repository.JpaRepository

interface ShipmentRepository : JpaRepository<Shipment, Long> {

    fun existsByOrderId(orderId: Long): Boolean

    fun findAllByMemberIdOrderByIdDesc(memberId: Long): List<Shipment>

    fun findByOrderIdAndMemberId(orderId: Long, memberId: Long): Shipment?

    fun findByIdAndMemberId(id: Long, memberId: Long): Shipment?

    fun findAllByOrderByIdDesc(): List<Shipment>

    fun findAllByStatusOrderByIdDesc(status: ShipmentStatus): List<Shipment>
}
