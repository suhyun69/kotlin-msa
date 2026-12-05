package com.example.payment.domain

import org.springframework.data.jpa.repository.JpaRepository

interface PaymentRepository : JpaRepository<Payment, Long> {

    /** 주문당 승인된 결제는 하나만 (중복 결제 방지) */
    fun existsByOrderIdAndStatus(orderId: Long, status: PaymentStatus): Boolean

    /** 이 주문의 결제 기록이 있는지 (SAGA 결제 멱등성) */
    fun existsByOrderId(orderId: Long): Boolean

    /** 주문의 승인된 결제 (부분 유니크 인덱스로 최대 하나) */
    fun findByOrderIdAndStatus(orderId: Long, status: PaymentStatus): Payment?

    fun findAllByMemberIdOrderByIdDesc(memberId: Long): List<Payment>

    fun findAllByMemberIdAndOrderIdOrderByIdDesc(memberId: Long, orderId: Long): List<Payment>

    fun findByIdAndMemberId(id: Long, memberId: Long): Payment?

    fun findAllByOrderByIdDesc(): List<Payment>

    fun findAllByStatusOrderByIdDesc(status: PaymentStatus): List<Payment>
}
