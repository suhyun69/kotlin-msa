package com.example.order.service

import com.example.order.client.ProductServiceClient
import com.example.order.client.ProductServiceUnavailableException
import com.example.order.command.CancelOrderCommand
import com.example.order.command.ChangeOrderStatusCommand
import com.example.order.command.CreateOrderCommand
import com.example.order.command.UpdateShippingInfoCommand
import com.example.order.domain.Order
import com.example.order.domain.OrderRepository
import com.example.order.domain.OrderStatus
import com.example.order.event.OrderCreatedEvent
import com.example.order.event.OrderPaidEvent
import com.example.order.event.OrderStatusChangedEvent
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import jakarta.persistence.EntityNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

/**
 * 주문 Command Handler (wikidocs 09.02, CQRS 의 쓰기 쪽)
 *
 * 명령을 받아 ① 애그리거트(Order)를 불러오고 ② 애그리거트의 메서드에 상태 변경을 맡긴다.
 * 비즈니스 규칙(취소·배송지 변경 가능 여부 등)은 Order 가 지키고, 여기서는 흐름만 조율한다.
 * 변경은 JPA 변경 감지(dirty checking)로 커밋 시 UPDATE 된다.
 *
 * 명령은 결과 데이터를 돌려주지 않는다. (생성만 새 주문 ID) 조회는 OrderQueryService 가 맡는다.
 *
 * 읽기 모델(order_summaries)은 모른다 (09.04): 상태가 바뀌면 이벤트만 던지고,
 * 커밋된 이벤트(outbox → Debezium → Kafka)를 프로젝터(OrderProjector)가 받아 읽기 모델을 고친다.
 * (한 트랜잭션에서 두 모델에 모두 쓰는 '듀얼 라이트'는 하지 않는다)
 *
 * 비즈니스 메트릭 (18.02): 생성된 주문 수를 카운터 orders.placed 로 센다 → Prometheus 의 orders_placed_total
 * (책은 orders.created.total. created 가 들어간 이름은 피한다: Prometheus 클라이언트가 _created 를 OpenMetrics 예약 접미사로 보고 떼어 내
 *  orders.created 가 orders_total 로 나옴)
 */
@Service
class OrderService(
    private val orderRepository: OrderRepository,
    private val productServiceClient: ProductServiceClient, // WebClient + 코루틴 (12.05, 전: Feign)
    private val transactionTemplate: TransactionTemplate, // suspend 함수는 @Transactional(스레드 기반 JPA 트랜잭션) 대신 이것으로
    private val eventPublisher: ApplicationEventPublisher, // 스프링 내부 이벤트 → 같은 트랜잭션으로 outbox 기록 (11.04)
    meterRegistry: MeterRegistry,
) {
    private val ordersPlaced: Counter = Counter.builder("orders.placed")
        .description("생성(커밋)된 주문 수")
        .register(meterRegistry)

    /**
     * 주문 생성. 상품마다 product-service 를 호출해 판매 중인지, 재고가 충분한지 확인한다.
     * (재고 차감은 하지 않는다: 여러 서비스에 걸친 처리는 10장 SAGA 에서)
     *
     * 12.05: suspend 함수. ① 상품 조회는 트랜잭션 밖에서 상품마다 동시에(async) 보내고, 응답을 기다리는 동안 스레드를 놓는다.
     * ② 저장만 짧은 JPA 트랜잭션으로 IO 스레드에서. (전: 트랜잭션·DB 커넥션을 잡은 채 Feign 호출을 하나씩 차례로)
     * @return 생성된 주문 ID
     */
    suspend fun createOrder(command: CreateOrderCommand): Long {
        // 상품 N개 → 요청 N개를 한꺼번에. 전체 시간 ≈ 가장 느린 응답 하나 (Feign 순차 호출은 응답 시간의 합)
        // supervisorScope + 차례로 await: 여러 상품이 실패해도 주문 줄 순서상 첫 실패를 알린다 (먼저 끝난 실패가 아니라)
        val products = supervisorScope {
            command.lines.map { line -> async { productServiceClient.getProduct(line.productId) } }.map { it.await() }
        }
        command.lines.zip(products).forEach { (line, product) ->
            // 폴백 응답이면 상품 서비스 장애 → 사용자에게 부드러운 안내 (503)
            if (product.unavailable) {
                throw ProductServiceUnavailableException("일시적인 오류로 주문할 수 없습니다. 잠시 후 다시 시도해주세요.")
            }
            check(product.onSale) { "판매 중인 상품이 아닙니다: ${product.name}" }
            check(product.stockQuantity >= line.quantity) {
                "재고가 부족합니다: ${product.name} (재고 ${product.stockQuantity}, 주문 ${line.quantity})"
            }
        }

        // 블로킹 JPA 는 IO 스레드로 옮겨 한 스레드에서 트랜잭션 (outbox 기록도 같은 트랜잭션: OrderEventRecorder)
        val orderId = withContext(Dispatchers.IO) {
            transactionTemplate.execute {
                val order = Order.create(
                    memberId = command.memberId,
                    lines = command.lines,
                    receiverName = command.receiverName,
                    receiverPhone = command.receiverPhone,
                    address = command.address,
                )
                val saved = orderRepository.save(order)
                eventPublisher.publishEvent(OrderCreatedEvent.from(saved))
                saved.id!!
            }!!
        }
        // 커밋된 뒤에 센다 (책은 save 직후: 그 뒤 롤백되면 없는 주문까지 셈). 검증 실패(400·409)·롤백은 세지 않음
        ordersPlaced.increment()
        return orderId
    }

    /** 배송지 변경 (결제 전에만 가능: Order.updateShippingInfo 의 규칙). 읽기 모델에 배송지가 없으므로 이벤트 없음 */
    @Transactional
    fun updateShippingInfo(command: UpdateShippingInfoCommand) {
        val order = findMyOrder(command.memberId, command.orderId)
        order.updateShippingInfo(command.receiverName, command.receiverPhone, command.address)
    }

    /** 고객 주문 취소 (배송 시작 전까지만 가능: Order.cancel 의 규칙) */
    @Transactional
    fun cancelOrder(command: CancelOrderCommand) {
        val order = findMyOrder(command.memberId, command.orderId)
        order.cancel()
        eventPublisher.publishEvent(OrderStatusChangedEvent.from(order))
    }

    /**
     * 주문 SAGA 마지막 단계: 재고 차감 성공 → 주문 확정 (wikidocs 10.05)
     * 책의 CONFIRMED 대신 기존 PAID 로 바꾼다 → OrderPaidEvent 로 shipping 이 배송을 만든다 (07장 흐름 그대로).
     *
     * 멱등성: 이미 확정(PAID 이후)이면 false (같은 이벤트가 다시 옴).
     * 취소된 주문이면 IllegalStateException → 재시도 후 DLT. (SAGA 도중 고객이 취소한 경우: 결제·재고가 남으므로 수동 확인 필요)
     */
    @Transactional
    fun confirmOrderForSaga(orderId: Long): Boolean {
        val order = orderRepository.findByIdOrNull(orderId) ?: throw notFound(orderId)
        return when (order.status) {
            OrderStatus.CREATED -> {
                changeStatus(ChangeOrderStatusCommand(orderId, OrderStatus.PAID))
                true
            }
            OrderStatus.CANCELLED -> throw IllegalStateException("이미 취소된 주문의 재고가 차감되었습니다: $orderId (결제·재고 수동 확인 필요)")
            else -> false
        }
    }

    /**
     * SAGA 보상: 다른 서비스의 실패(재고 차감 실패 등)로 주문을 취소한다. (wikidocs 10.04)
     * 멱등성: 이미 취소된 주문이면 건너뛴다 (같은 실패 이벤트가 다시 올 수 있음).
     * 배송이 시작된 주문 등 취소할 수 없으면 IllegalStateException → 재시도 후 DLT (사람이 확인)
     * @return 이번에 취소했으면 true
     */
    @Transactional
    fun cancelOrderForSaga(orderId: Long, reason: String): Boolean {
        val order = orderRepository.findByIdOrNull(orderId) ?: throw notFound(orderId)
        if (order.status == OrderStatus.CANCELLED) return false
        order.cancel(reason)
        eventPublisher.publishEvent(OrderStatusChangedEvent.from(order)) // 읽기 모델(목록)도 취소로
        return true
    }

    /** 관리자 상태 변경. 결제 완료가 되면 이벤트를 발행한다 */
    @Transactional
    fun changeStatus(command: ChangeOrderStatusCommand) {
        val order = orderRepository.findByIdOrNull(command.orderId) ?: throw notFound(command.orderId)
        order.changeStatus(command.status)
        // OrderEventRecorder 가 같은 트랜잭션으로 outbox 에 기록 → 커밋되면 Debezium 이 발행 (롤백되면 둘 다 없음)
        eventPublisher.publishEvent(OrderStatusChangedEvent.from(order)) // 읽기 모델용 (모든 상태)
        if (command.status == OrderStatus.PAID) { // 결제 완료 → shipping 용
            eventPublisher.publishEvent(OrderPaidEvent.from(order))
        }
    }

    /** 다른 회원의 주문은 존재 여부도 드러내지 않도록 404 로 처리 */
    private fun findMyOrder(memberId: Long, orderId: Long): Order =
        orderRepository.findByIdAndMemberId(orderId, memberId) ?: throw notFound(orderId)
}

internal fun notFound(orderId: Long) = EntityNotFoundException("해당 ID의 주문을 찾을 수 없습니다: $orderId")
