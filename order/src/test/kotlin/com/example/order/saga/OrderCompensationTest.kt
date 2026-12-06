package com.example.order.saga

import com.example.order.awaitAsync
import com.example.order.FakeProductService
import com.example.order.TestcontainersConfiguration
import com.example.order.api.CreateOrderRequest
import com.example.order.api.OrderItemRequest
import com.example.order.domain.OrderRepository
import com.example.order.domain.OrderStatus
import com.example.order.query.OrderSummaryRepository
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.testcontainers.kafka.KafkaContainer
import tools.jackson.databind.json.JsonMapper
import kotlin.time.Duration.Companion.seconds

/**
 * SAGA 보상 트랜잭션 통합 테스트 (10.04): 재고 차감 실패 이벤트가 오면 주문이 사유와 함께 취소된다.
 * product 의 발행(10.05)은 테스트가 일반 KafkaProducer 로 대신한다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class OrderCompensationTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val orderRepository: OrderRepository,
    private val orderSummaryRepository: OrderSummaryRepository,
    private val kafka: KafkaContainer,
) : DescribeSpec({

    val producer by lazy {
        KafkaProducer(mapOf<String, Any>(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers), StringSerializer(), StringSerializer())
    }
    afterSpec { producer.close() }

    beforeEach {
        FakeProductService.clear()
        FakeProductService.register(id = 1, name = "키보드", price = 50_000, stockQuantity = 10)
    }

    fun createOrder(memberId: Long): Long {
        val body = mockMvc.post("/api/v1/orders") {
            header("X-Member-Id", memberId)
            contentType = MediaType.APPLICATION_JSON
            content = jsonMapper.writeValueAsString(
                CreateOrderRequest(
                    items = listOf(OrderItemRequest(productId = 1, productName = "키보드", unitPrice = 50_000, quantity = 2)),
                    receiverName = "홍길동",
                    receiverPhone = "010-1234-5678",
                    address = "서울시 강남구",
                ),
            )
        }.awaitAsync().andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return jsonMapper.readTree(body)["id"].asLong()
    }

    fun publishStockDecreaseFailed(orderId: Long, reason: String = "재고가 부족합니다: 키보드") {
        val json = """{"orderId":$orderId,"memberId":601,"reason":"$reason","orderLines":[{"productId":1,"quantity":2}]}"""
        producer.send(ProducerRecord(SagaTopics.STOCK_DECREASE_FAILED, "$orderId", json)).get()
    }

    fun order(orderId: Long) = orderRepository.findByIdOrNull(orderId).shouldNotBeNull()

    describe("재고 차감 실패 → 주문 취소") {
        it("주문이 사유와 함께 취소되고, 목록(읽기 모델)도 취소로 바뀐다") {
            val id = createOrder(memberId = 601)
            publishStockDecreaseFailed(id)

            eventually(15.seconds) {
                order(id).status shouldBe OrderStatus.CANCELLED
                order(id).cancelReason shouldBe "재고가 부족합니다: 키보드"
            }
            mockMvc.get("/api/v1/orders/$id") { header("X-Member-Id", 601) }
                .andExpect { jsonPath("$.cancelReason") { value("재고가 부족합니다: 키보드") } }
            eventually(15.seconds) { orderSummaryRepository.findByIdOrNull(id)?.status shouldBe OrderStatus.CANCELLED }
        }

        it("결제 완료(PAID) 주문도 취소된다 (SAGA 에서 재고 차감은 결제 뒤 단계)") {
            val id = createOrder(memberId = 602)
            mockMvc.patch("/api/v1/admin/orders/$id/status") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"status":"PAID"}"""
            }
            publishStockDecreaseFailed(id)

            eventually(15.seconds) { order(id).status shouldBe OrderStatus.CANCELLED }
        }

        it("같은 실패 이벤트가 다시 와도 결과는 같다 (멱등성: 첫 사유 유지)") {
            val id = createOrder(memberId = 603)
            publishStockDecreaseFailed(id, reason = "첫 번째")
            publishStockDecreaseFailed(id, reason = "두 번째")

            eventually(15.seconds) { order(id).status shouldBe OrderStatus.CANCELLED }
            Thread.sleep(1_000) // 두 번째 이벤트 처리 대기
            order(id).cancelReason shouldBe "첫 번째"
        }
    }
})
