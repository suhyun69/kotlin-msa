package com.example.product.domain

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Transient
import org.springframework.data.domain.Persistable
import java.time.LocalDateTime

/**
 * 주문의 재고 차감 처리 기록 (10.05). 주문 ID 가 기본 키라 주문당 하나만 생긴다 → 멱등성 키.
 * 재고 차감과 같은 트랜잭션에 저장되므로 "차감했는데 기록이 없음" 같은 어긋남이 없다.
 */
@Entity
@Table(name = "stock_deductions")
class StockDeduction private constructor(
    @Id
    val orderId: Long,

    @Enumerated(EnumType.STRING)
    val result: StockDeductionResult,

    val reason: String?,

    val processedAt: LocalDateTime = LocalDateTime.now(),
) : Persistable<Long> {

    // 키를 직접 정하므로, save 가 먼저 SELECT 하지 않고 바로 INSERT 하도록 "새 엔티티"라고 알려준다
    // (같은 주문이 동시에 처리되면 두 번째 INSERT 가 기본 키 충돌로 실패 → 트랜잭션 롤백 → 재시도 때 '이미 처리됨')
    @Transient
    private var isNewEntity = true

    override fun getId(): Long = orderId
    override fun isNew(): Boolean = isNewEntity

    @jakarta.persistence.PostLoad
    @jakarta.persistence.PostPersist
    private fun markNotNew() {
        isNewEntity = false
    }

    companion object {
        fun decreased(orderId: Long) = StockDeduction(orderId, StockDeductionResult.DECREASED, null)
        fun failed(orderId: Long, reason: String) = StockDeduction(orderId, StockDeductionResult.FAILED, reason.take(500))
    }
}

enum class StockDeductionResult { DECREASED, FAILED }
