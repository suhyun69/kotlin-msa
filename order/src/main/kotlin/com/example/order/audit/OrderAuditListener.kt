package com.example.order.audit

import com.example.order.config.ApplicationCoroutineScope
import com.example.order.event.OrderCreatedEvent
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.launch
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 주문 생성 감사 로그를 응답을 막지 않고 별도 코루틴으로 남긴다. (12.03: CoroutineScope + launch)
 *
 * 책은 OrderService.createOrder 안에서 launch 하지만, 그러면 주문이 롤백돼도 감사 로그는 남는다.
 * 여기서는 커밋된 뒤(AFTER_COMMIT)에 launch 한다. launch 는 즉시 반환하므로 API 응답은 기다리지 않는다.
 * (감사 로그는 "최선을 다해" 남김: 실패해도 주문에는 영향이 없고 에러 로그만 남는다)
 */
@Component
class OrderAuditListener(
    private val scope: ApplicationCoroutineScope,
    private val auditLogService: AuditLogService,
) {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: OrderCreatedEvent) {
        scope.launch(CoroutineName("audit-order-${event.orderId}")) {
            auditLogService.record(
                action = "ORDER_CREATED",
                details = "Order ${event.orderId} created by member ${event.memberId} (total ${event.totalAmount})",
                fields = mapOf("orderId" to event.orderId, "memberId" to event.memberId, "amount" to event.totalAmount),
            )
        }
    }
}
