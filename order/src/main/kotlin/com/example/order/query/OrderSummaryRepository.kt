package com.example.order.query

import org.springframework.data.jpa.repository.JpaRepository

/** 조회 전용 리포지토리: order_summaries 만 읽는다 */
interface OrderSummaryRepository : JpaRepository<OrderSummary, Long> {

    /** 회원의 주문 목록 (최신순). 인덱스 (member_id, ordered_at DESC) 하나로 처리 */
    fun findByMemberIdOrderByOrderedAtDescOrderIdDesc(memberId: Long): List<OrderSummary>
}
