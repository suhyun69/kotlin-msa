package com.example.order.client

import com.example.order.awaitAsync
import com.example.order.FakeProductService
import com.example.order.TestcontainersConfiguration
import com.example.order.api.CreateOrderRequest
import com.example.order.api.OrderItemRequest
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/**
 * product 호출 안정성 통합 테스트: 가짜 product-service 에 장애를 일으키고
 * 재시도(06.05) → 서킷 브레이커(06.04) → 폴백(06.05)이 어떻게 반응하는지 확인한다.
 * 12.05 부터 Feign 대신 WebClient + 코루틴(Resilience4j 코루틴 확장)이지만 동작은 같아야 한다.
 * (설정: config-repo/order-service.yml 의 resilience4j.*, clients.*)
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class ProductResilienceTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val circuitBreakerRegistry: CircuitBreakerRegistry,
) : DescribeSpec({

    val circuitBreaker = { circuitBreakerRegistry.circuitBreaker("product-service") }
    val fallbackMessage = "일시적인 오류로 주문할 수 없습니다. 잠시 후 다시 시도해주세요."

    beforeEach {
        FakeProductService.clear()
        FakeProductService.register(id = 1, name = "키보드", price = 50_000, stockQuantity = 10)
        circuitBreaker().reset() // 테스트마다 CLOSED, 기록 초기화
    }

    fun order(vararg productIds: Long = longArrayOf(1)) = mockMvc.post("/api/v1/orders") {
        header("X-Member-Id", 7)
        contentType = MediaType.APPLICATION_JSON
        content = jsonMapper.writeValueAsString(
            CreateOrderRequest(
                items = productIds.map { OrderItemRequest(productId = it, productName = "키보드", unitPrice = 50_000, quantity = 1) },
                receiverName = "홍길동",
                receiverPhone = "010-1234-5678",
                address = "서울시 강남구",
            ),
        )
    }.awaitAsync()

    describe("재시도 (Retry)") {
        it("일시적 503 두 번 뒤 성공하면 주문이 된다 (총 3번 호출, 서킷에는 성공 1건)") {
            FakeProductService.failNext(503, times = 2)

            order().andExpect { status { isCreated() } }
            FakeProductService.hits.get() shouldBe 3
            circuitBreaker().metrics.numberOfSuccessfulCalls shouldBe 1
            circuitBreaker().metrics.numberOfFailedCalls shouldBe 0
        }

        it("3번 모두 503 이면 재시도를 멈추고 폴백 (서킷에는 실패 1건)") {
            FakeProductService.failNext(503, times = 3)

            order().andExpect {
                status { isServiceUnavailable() }
                jsonPath("$.detail") { value(fallbackMessage) }
            }
            FakeProductService.hits.get() shouldBe 3
            circuitBreaker().metrics.numberOfFailedCalls shouldBe 1
        }

        it("500(서버 버그)과 404 는 재시도하지 않는다") {
            FakeProductService.failNext(500)
            order().andExpect { status { isServiceUnavailable() } }
            FakeProductService.hits.get() shouldBe 1

            order(999).andExpect { status { isBadRequest() } }
            FakeProductService.hits.get() shouldBe 2
        }
    }

    describe("서킷 브레이커 + 폴백") {
        it("product-service 이름의 서킷으로 호출되고, 정상 호출은 CLOSED 를 유지한다") {
            order().andExpect { status { isCreated() } }
            circuitBreaker().state shouldBe CircuitBreaker.State.CLOSED
            circuitBreaker().metrics.numberOfSuccessfulCalls shouldBe 1
        }

        it("장애가 이어지면 OPEN, 이후에는 product 를 호출하지 않고 폴백으로 즉시 안내") {
            FakeProductService.failing = true // 계속 500

            repeat(10) { order().andExpect { status { isServiceUnavailable() } } }
            circuitBreaker().state shouldBe CircuitBreaker.State.OPEN
            FakeProductService.hits.get() shouldBe 10

            // OPEN: 네트워크 요청 없이 폴백 응답 → 예외 대신 부드러운 안내
            order().andExpect {
                status { isServiceUnavailable() }
                jsonPath("$.detail") { value(fallbackMessage) }
            }
            FakeProductService.hits.get() shouldBe 10
        }

        it("HALF_OPEN 에서 시험 호출 3번이 성공하면 다시 CLOSED") {
            FakeProductService.failing = true
            repeat(10) { order() }
            circuitBreaker().state shouldBe CircuitBreaker.State.OPEN

            // 장애 복구 + 대기 시간(5초) 경과를 흉내 내 HALF_OPEN 으로 전환
            FakeProductService.failing = false
            circuitBreaker().transitionToHalfOpenState()

            repeat(3) { order().andExpect { status { isCreated() } } }
            circuitBreaker().state shouldBe CircuitBreaker.State.CLOSED
        }

        it("없는 상품(404)은 폴백으로 덮지 않고 400, 서킷 실패로도 세지 않는다") {
            repeat(12) {
                order(999).andExpect {
                    status { isBadRequest() }
                    jsonPath("$.detail") { value("존재하지 않는 상품입니다: 999") }
                }
            }
            circuitBreaker().state shouldBe CircuitBreaker.State.CLOSED
            circuitBreaker().metrics.numberOfFailedCalls shouldBe 0
        }
    }

    describe("WebClient + 코루틴 (12.05)") {
        it("상품 여러 개는 동시에 조회한다: 1.5초씩 걸리는 상품 2개 주문이 3초가 아니라 약 1.5초") {
            FakeProductService.register(id = 2, name = "마우스", price = 20_000, stockQuantity = 10)
            FakeProductService.delayMillis = 1_500

            val elapsed = measureTime { order(1, 2).andExpect { status { isCreated() } } }
            FakeProductService.hits.get() shouldBe 2
            elapsed shouldBeLessThan 2_500.milliseconds
        }

        it("응답이 2초(clients.response-timeout) 넘게 걸리면 재시도하고, 전체 4초(타임 리미터)가 지나면 폴백") {
            FakeProductService.delayMillis = 3_000 // 매번 응답 타임아웃

            val elapsed = measureTime {
                order().andExpect {
                    status { isServiceUnavailable() }
                    jsonPath("$.detail") { value(fallbackMessage) }
                }
            }
            FakeProductService.hits.get() shouldBe 2 // 2초 + 0.1초 대기 + 재시도 중 4초에서 끊김 (3번째 시도 전)
            elapsed shouldBeLessThan 5.seconds // 게이트웨이 응답 타임아웃(5초) 안에 503 으로 안내
            circuitBreaker().metrics.numberOfFailedCalls shouldBe 1
        }
    }
})
