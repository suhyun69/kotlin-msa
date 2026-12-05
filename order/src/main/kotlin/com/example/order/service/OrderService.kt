package com.example.order.service

import com.example.order.api.ChangeOrderStatusRequest
import com.example.order.api.CreateOrderRequest
import com.example.order.api.OrderResponse
import com.example.order.api.toLine
import com.example.order.api.toResponse
import com.example.order.client.ProductResponse
import com.example.order.client.ProductServiceClient
import com.example.order.client.ProductServiceUnavailableException
import com.example.order.domain.Order
import com.example.order.domain.OrderRepository
import com.example.order.domain.OrderStatus
import feign.FeignException
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import jakarta.persistence.EntityNotFoundException
import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class OrderService(
    private val orderRepository: OrderRepository,
    private val productServiceClient: ProductServiceClient, // Feign 클라이언트 주입
) {
    /**
     * 주문 생성. 상품마다 product-service 를 호출해 판매 중인지, 재고가 충분한지 확인한다.
     * (재고 차감은 하지 않는다: 여러 서비스에 걸친 처리는 10장 SAGA 에서)
     */
    @Transactional
    fun createOrder(memberId: Long, request: CreateOrderRequest): OrderResponse {
        request.items.forEach { item ->
            // 마치 로컬 메서드처럼 호출 (HTTP·URL·서비스 디스커버리는 Feign 이 처리)
            val product = getProduct(item.productId)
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
        return order.apply { changeStatus(request.status) }.toResponse()
    }

    /** 다른 회원의 주문은 존재 여부도 드러내지 않도록 404 로 처리 */
    private fun findMyOrder(memberId: Long, orderId: Long): Order =
        orderRepository.findByIdAndMemberId(orderId, memberId)
            ?: throw EntityNotFoundException("해당 ID의 주문을 찾을 수 없습니다: $orderId")

    /**
     * product-service 호출 결과를 주문 서비스의 예외로 바꾼다.
     * 서킷 브레이커가 켜져 있고 폴백이 없으면, 실패는 NoFallbackAvailableException 으로 한 번 감싸져 나온다.
     * - 404 (없는 상품): 주문 요청이 잘못된 것 → 400
     * - 서킷 OPEN(CallNotPermittedException), 타임아웃, 연결 실패, 5xx: 상품 서비스 장애 → 503
     */
    private fun getProduct(productId: Long): ProductResponse =
        try {
            productServiceClient.getProduct(productId)
        } catch (e: NoFallbackAvailableException) {
            when (val cause = e.cause) {
                is FeignException.NotFound -> throw IllegalArgumentException("존재하지 않는 상품입니다: $productId")
                is CallNotPermittedException ->
                    throw ProductServiceUnavailableException("상품 서비스 장애로 주문할 수 없습니다. 잠시 후 다시 시도하세요. (서킷 OPEN)", cause)
                else -> throw ProductServiceUnavailableException("상품 서비스 호출에 실패했습니다. 잠시 후 다시 시도하세요.", cause)
            }
        }
}
