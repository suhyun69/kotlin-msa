package com.example.order.service

import com.example.order.api.ChangeOrderStatusRequest
import com.example.order.api.CreateOrderRequest
import com.example.order.api.OrderResponse
import com.example.order.api.toLine
import com.example.order.api.toResponse
import com.example.order.domain.Order
import com.example.order.domain.OrderRepository
import com.example.order.domain.OrderStatus
import jakarta.persistence.EntityNotFoundException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class OrderService(
    private val orderRepository: OrderRepository,
) {
    @Transactional
    fun createOrder(memberId: Long, request: CreateOrderRequest): OrderResponse {
        val order = Order.create(
            memberId = memberId,
            lines = request.items.map { it.toLine() },
            receiverName = request.receiverName,
            receiverPhone = request.receiverPhone,
            address = request.address,
        )
        return orderRepository.save(order).toResponse()
    }

    fun getMyOrders(memberId: Long): List<OrderResponse> =
        orderRepository.findAllByMemberIdOrderByIdDesc(memberId).map { it.toResponse() }

    fun getMyOrder(memberId: Long, orderId: Long): OrderResponse = findMyOrder(memberId, orderId).toResponse()

    @Transactional
    fun cancelMyOrder(memberId: Long, orderId: Long): OrderResponse =
        findMyOrder(memberId, orderId).apply { cancel() }.toResponse()

    // --- 관리자 ---

    fun getAllOrders(status: OrderStatus?): List<OrderResponse> =
        (if (status == null) orderRepository.findAllByOrderByIdDesc() else orderRepository.findAllByStatusOrderByIdDesc(status))
            .map { it.toResponse() }

    @Transactional
    fun changeStatus(orderId: Long, request: ChangeOrderStatusRequest): OrderResponse {
        val order = orderRepository.findByIdOrNull(orderId)
            ?: throw EntityNotFoundException("해당 ID의 주문을 찾을 수 없습니다: $orderId")
        return order.apply { changeStatus(request.status) }.toResponse()
    }

    /** 다른 회원의 주문은 존재 여부도 드러내지 않도록 404 로 처리 */
    private fun findMyOrder(memberId: Long, orderId: Long): Order =
        orderRepository.findByIdAndMemberId(orderId, memberId)
            ?: throw EntityNotFoundException("해당 ID의 주문을 찾을 수 없습니다: $orderId")
}
