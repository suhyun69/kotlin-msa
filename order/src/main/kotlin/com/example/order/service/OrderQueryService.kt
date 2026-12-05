package com.example.order.service

import com.example.order.api.OrderResponse
import com.example.order.api.OrderSummaryResponse
import com.example.order.api.toResponse
import com.example.order.domain.OrderRepository
import com.example.order.domain.OrderStatus
import com.example.order.query.OrderSummaryRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 주문 Query Handler (wikidocs 09.03, CQRS 의 읽기 쪽)
 *
 * - 내 주문 목록: 읽기 모델(order_summaries)만 조회 → 조인·계산 없이 바로 응답
 * - 상세·관리자 목록: 아직 쓰기 모델을 읽는다 (항목·배송지까지 필요한 화면이라 요약 모델로는 부족)
 */
@Service
@Transactional(readOnly = true) // 조회 전용
class OrderQueryService(
    private val orderSummaryRepository: OrderSummaryRepository,
    private val orderRepository: OrderRepository,
) {
    fun getMyOrders(memberId: Long): List<OrderSummaryResponse> =
        orderSummaryRepository.findByMemberIdOrderByOrderedAtDescOrderIdDesc(memberId).map { it.toResponse() }

    fun getMyOrder(memberId: Long, orderId: Long): OrderResponse =
        (orderRepository.findByIdAndMemberId(orderId, memberId) ?: throw notFound(orderId)).toResponse()

    fun getAllOrders(status: OrderStatus?): List<OrderResponse> =
        (if (status == null) orderRepository.findAllByOrderByIdDesc() else orderRepository.findAllByStatusOrderByIdDesc(status))
            .map { it.toResponse() }
}
