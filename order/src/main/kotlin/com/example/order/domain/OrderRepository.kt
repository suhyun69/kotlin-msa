package com.example.order.domain

import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository

interface OrderRepository : JpaRepository<Order, Long> {

    // 주문 항목을 함께 조회 (N+1 방지)
    @EntityGraph(attributePaths = ["_items"])
    fun findAllByMemberIdOrderByIdDesc(memberId: Long): List<Order>

    @EntityGraph(attributePaths = ["_items"])
    fun findByIdAndMemberId(id: Long, memberId: Long): Order?

    @EntityGraph(attributePaths = ["_items"])
    fun findAllByOrderByIdDesc(): List<Order>

    @EntityGraph(attributePaths = ["_items"])
    fun findAllByStatusOrderByIdDesc(status: OrderStatus): List<Order>
}
