package com.example.order.service

import com.example.order.api.OrderResponse
import com.example.order.api.toResponse
import com.example.order.domain.OrderRepository
import com.example.order.domain.OrderStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 주문 조회 (CQRS 의 읽기 쪽). 09.02 에서 명령(OrderService)과 분리만 해 두었다.
 * 아직은 쓰기 모델(Order 애그리거트)을 그대로 읽어 응답으로 바꾼다 → 09.03 에서 조회 전용 모델로 최적화
 */
@Service
@Transactional(readOnly = true)
class OrderQueryService(
    private val orderRepository: OrderRepository,
) {
    fun getMyOrders(memberId: Long): List<OrderResponse> =
        orderRepository.findAllByMemberIdOrderByIdDesc(memberId).map { it.toResponse() }

    fun getMyOrder(memberId: Long, orderId: Long): OrderResponse =
        (orderRepository.findByIdAndMemberId(orderId, memberId) ?: throw notFound(orderId)).toResponse()

    fun getAllOrders(status: OrderStatus?): List<OrderResponse> =
        (if (status == null) orderRepository.findAllByOrderByIdDesc() else orderRepository.findAllByStatusOrderByIdDesc(status))
            .map { it.toResponse() }
}
