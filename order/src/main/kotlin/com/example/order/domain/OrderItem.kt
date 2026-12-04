package com.example.order.domain

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table

/** 주문 항목. 상품은 다른 서비스의 데이터이므로 ID 와 주문 시점 스냅숏(이름·단가)만 가진다. */
@Entity
@Table(name = "order_items")
class OrderItem(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    val order: Order,

    val productId: Long,
    val productName: String,
    val unitPrice: Long,
    val quantity: Int,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    init {
        require(productName.isNotBlank()) { "상품명은 필수입니다." }
        require(unitPrice >= 0) { "단가는 0 이상이어야 합니다." }
        require(quantity > 0) { "수량은 1 이상이어야 합니다." }
    }

    val amount: Long get() = unitPrice * quantity
}
