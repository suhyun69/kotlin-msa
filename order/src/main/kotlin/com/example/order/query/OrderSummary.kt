package com.example.order.query

import com.example.order.domain.OrderStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDateTime

/**
 * 주문 목록 조회 전용 읽기 모델 (wikidocs 09.03)
 *
 * 쓰기 모델(Order 애그리거트)과 완전히 분리된 order_summaries 테이블에 저장한다.
 * 목록 화면에 필요한 값만 미리 계산해 둔 비정규화 데이터라, 조회 시 주문 항목 조인·합계 계산이 없다.
 * 비즈니스 규칙은 없다 (규칙은 쓰기 모델의 몫). 값은 쓰기 모델의 변경을 따라 '결과적으로' 맞춰진다.
 * 만들고 고치는 것은 프로젝터(OrderProjector)만 한다 (09.04)
 */
@Entity
@Table(name = "order_summaries")
class OrderSummary(
    @Id
    val orderId: Long, // 쓰기 모델의 주문 ID 와 같은 값

    val memberId: Long,

    // 비정규화: 쓰기 모델에서는 order_items 를 조인해야 얻는 값
    val productName: String, // 대표 상품명 (첫 번째 항목)
    val itemCount: Int,

    val totalAmount: Long,

    status: OrderStatus,

    val orderedAt: LocalDateTime,
) {
    @Enumerated(EnumType.STRING)
    var status: OrderStatus = status
        protected set

    /** 쓰기 모델에서 일어난 상태 변경을 그대로 반영 (검증하지 않는다: 이미 쓰기 모델이 검증한 사실) */
    fun applyStatus(status: OrderStatus) {
        this.status = status
    }
}
