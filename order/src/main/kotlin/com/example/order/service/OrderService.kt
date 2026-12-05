package com.example.order.service

import com.example.order.api.ChangeOrderStatusRequest
import com.example.order.api.CreateOrderRequest
import com.example.order.api.OrderResponse
import com.example.order.api.toLine
import com.example.order.api.toResponse
import com.example.order.client.ProductServiceClient
import com.example.order.client.ProductServiceUnavailableException
import com.example.order.domain.Order
import com.example.order.domain.OrderRepository
import com.example.order.domain.OrderStatus
import com.example.order.event.OrderPaidEvent
import jakarta.persistence.EntityNotFoundException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class OrderService(
    private val orderRepository: OrderRepository,
    private val productServiceClient: ProductServiceClient, // Feign 클라이언트 주입
    private val eventPublisher: ApplicationEventPublisher, // 스프링 내부 이벤트 (커밋 후 Kafka 로 발행)
) {
    /**
     * 주문 생성. 상품마다 product-service 를 호출해 판매 중인지, 재고가 충분한지 확인한다.
     * (재고 차감은 하지 않는다: 여러 서비스에 걸친 처리는 10장 SAGA 에서)
     */
    @Transactional
    fun createOrder(memberId: Long, request: CreateOrderRequest): OrderResponse {
        request.items.forEach { item ->
            // 마치 로컬 메서드처럼 호출 (HTTP·URL·서비스 디스커버리는 Feign 이 처리)
            val product = productServiceClient.getProduct(item.productId)
            // 폴백 응답이면 상품 서비스 장애 → 사용자에게 부드러운 안내 (503)
            if (product.unavailable) {
                throw ProductServiceUnavailableException("일시적인 오류로 주문할 수 없습니다. 잠시 후 다시 시도해주세요.")
            }
            check(product.onSale) { "판매 중인 상품이 아닙니다: ${product.name}" }
            check(product.stockQuantity >= item.quantity) {
                "재고가 부족합니다: ${product.name} (재고 ${product.stockQuantity}, 주문 ${item.quantity})"
            }
        }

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
        order.changeStatus(request.status)
        // 결제 완료 → 이벤트 발행 (실제 Kafka 전송은 커밋 후 OrderEventPublisher 가 수행)
        if (request.status == OrderStatus.PAID) {
            eventPublisher.publishEvent(OrderPaidEvent.from(order))
        }
        return order.toResponse()
    }

    /** 다른 회원의 주문은 존재 여부도 드러내지 않도록 404 로 처리 */
    private fun findMyOrder(memberId: Long, orderId: Long): Order =
        orderRepository.findByIdAndMemberId(orderId, memberId)
            ?: throw EntityNotFoundException("해당 ID의 주문을 찾을 수 없습니다: $orderId")
}
