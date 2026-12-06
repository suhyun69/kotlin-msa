package com.example.order.audit

import com.example.order.config.ApplicationCoroutineScope
import com.example.order.event.OrderCreatedEvent
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

/** 감사 로그 + 애플리케이션 코루틴 스코프 단위 테스트 (12.03) */
class OrderAuditTest : DescribeSpec({

    fun event(orderId: Long) = OrderCreatedEvent(orderId, memberId = 7, totalAmount = 120_000, orderLines = emptyList(), orderedAt = LocalDateTime.now())

    describe("OrderAuditListener") {
        it("감사 로그를 기다리지 않고 바로 반환하고, 감사 로그는 백그라운드 코루틴에서 남는다") {
            val scope = ApplicationCoroutineScope()
            val auditLogService = mockk<AuditLogService>()
            coEvery { auditLogService.record(any(), any(), any()) } coAnswers { delay(500) } // 느린 저장소 흉내
            val listener = OrderAuditListener(scope, auditLogService)

            measureTime { listener.on(event(1)) }.inWholeMilliseconds shouldBeLessThan 100

            coVerify(timeout = 2_000) {
                auditLogService.record(
                    "ORDER_CREATED",
                    "Order 1 created by member 7 (total 120000)",
                    mapOf("orderId" to 1L, "memberId" to 7L, "amount" to 120_000L), // 구조화된 로그 필드 (17.01)
                )
            }
            scope.destroy()
        }
    }

    describe("ApplicationCoroutineScope") {
        it("한 작업이 실패해도 스코프는 살아 있어 다음 작업이 실행된다 (SupervisorJob)") {
            val scope = ApplicationCoroutineScope()
            val done = AtomicBoolean(false)

            scope.launch { error("감사 로그 저장 실패") }.join()
            scope.launch { done.set(true) }.join()

            done.get() shouldBe true
            scope.isActive shouldBe true
            scope.destroy()
        }

        it("앱 종료 시 실행 중인 작업이 끝날 때까지 기다린 뒤 닫는다") {
            val scope = ApplicationCoroutineScope()
            val done = AtomicBoolean(false)
            scope.launch { delay(200); done.set(true) }

            scope.destroy()

            done.get() shouldBe true
            scope.isActive shouldBe false
        }

        it("제한 시간 안에 끝나지 않는 작업은 취소한다") {
            val scope = ApplicationCoroutineScope().apply { shutdownTimeout = 100.milliseconds }
            val done = AtomicBoolean(false)
            val job = scope.launch { delay(10_000); done.set(true) }

            measureTime { scope.destroy() }.inWholeMilliseconds shouldBeLessThan 2_000

            job.isCancelled shouldBe true
            done.get() shouldBe false
        }
    }
})
