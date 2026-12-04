package com.example.payment.domain

import org.springframework.data.jpa.repository.JpaRepository

interface PaymentRepository : JpaRepository<Payment, Long> {

    /** 주문당 승인된 결제는 하나만 (중복 결제 방지) */
    fun existsByOrderIdAndStatus(orderId: Long, status: PaymentStatus): Boolean

    fun findAllByMemberIdOrderByIdDesc(memberId: Long): List<Payment>

    fun findAllByMemberIdAndOrderIdOrderByIdDesc(memberId: Long, orderId: Long): List<Payment>

    fun findByIdAndMemberId(id: Long, memberId: Long): Payment?

    fun findAllByOrderByIdDesc(): List<Payment>

    fun findAllByStatusOrderByIdDesc(status: PaymentStatus): List<Payment>
}
