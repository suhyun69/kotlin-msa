package com.example.order.projection

import com.example.order.awaitAsync
import com.example.order.FakeProductService
import com.example.order.TestcontainersConfiguration
import com.example.order.api.CreateOrderRequest
import com.example.order.api.OrderItemRequest
import com.example.order.domain.OrderStatus
import com.example.order.event.OrderCreatedEvent
import com.example.order.event.OrderStatusChangedEvent
import com.example.order.event.OrderTopics
import com.example.order.query.OrderSummaryRepository
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.MediaType
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.testcontainers.kafka.KafkaContainer
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * 프로젝터 통합 테스트 (09.04): 명령 → 커밋 후 Kafka 이벤트 → 프로젝터 → 읽기 모델(order_summaries) → 목록 API
 * 동기화는 비동기라 eventually 로 기다린다. (최종 일관성)
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class OrderProjectorTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val orderSummaryRepository: OrderSummaryRepository,
    private val kafka: KafkaContainer,
) : DescribeSpec({

    // 순서가 뒤바뀐 이벤트·중복 이벤트를 직접 넣기 위한 일반 프로듀서 (값 = JSON)
    val producer by lazy {
        KafkaProducer(mapOf<String, Any>(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers), StringSerializer(), StringSerializer())
    }
    afterSpec { producer.close() }

    fun send(topic: String, orderId: Long, event: Any) {
        producer.send(ProducerRecord(topic, "$orderId", jsonMapper.writeValueAsString(event))).get()
    }

    beforeEach {
        FakeProductService.clear()
        FakeProductService.register(id = 1, name = "키보드", price = 50_000, stockQuantity = 10)
        FakeProductService.register(id = 2, name = "마우스", price = 20_000, stockQuantity = 10)
    }

    fun createOrder(memberId: Long): Long {
        val body = mockMvc.post("/api/v1/orders") {
            header("X-Member-Id", memberId)
            contentType = MediaType.APPLICATION_JSON
            content = jsonMapper.writeValueAsString(
                CreateOrderRequest(
                    items = listOf(
                        OrderItemRequest(productId = 1, productName = "키보드", unitPrice = 50_000, quantity = 2),
                        OrderItemRequest(productId = 2, productName = "마우스", unitPrice = 20_000, quantity = 1),
                    ),
                    receiverName = "홍길동",
                    receiverPhone = "010-1234-5678",
                    address = "서울시 강남구",
                ),
            )
        }.awaitAsync().andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return jsonMapper.readTree(body)["id"].asLong()
    }

    fun changeStatus(orderId: Long, status: String) = mockMvc.patch("/api/v1/admin/orders/$orderId/status") {
        contentType = MediaType.APPLICATION_JSON
        content = """{"status":"$status"}"""
    }.andExpect { status { isNoContent() } }

    fun statusOf(orderId: Long) = orderSummaryRepository.findByIdOrNull(orderId).shouldNotBeNull().status

    describe("명령 → 이벤트 → 읽기 모델") {
        it("주문을 만들면 잠시 뒤 목록에 요약이 보인다") {
            val id = createOrder(memberId = 501)

            eventually(15.seconds) {
                mockMvc.get("/api/v1/orders") { header("X-Member-Id", 501) }.andExpect {
                    jsonPath("$.length()") { value(1) }
                    jsonPath("$[0].id") { value(id) }
                    jsonPath("$[0].productName") { value("키보드") } // 비정규화: 첫 항목 이름
                    jsonPath("$[0].itemCount") { value(2) }
                    jsonPath("$[0].totalAmount") { value(120_000) }
                    jsonPath("$[0].status") { value("CREATED") }
                }
            }
        }

        it("상태 변경(결제 → 취소)이 읽기 모델에 차례로 반영된다") {
            val id = createOrder(memberId = 502)
            eventually(15.seconds) { statusOf(id) shouldBe OrderStatus.CREATED }

            changeStatus(id, "PAID")
            eventually(15.seconds) { statusOf(id) shouldBe OrderStatus.PAID }

            mockMvc.post("/api/v1/orders/$id/cancel") { header("X-Member-Id", 502) }
                .andExpect { status { isNoContent() } }
            eventually(15.seconds) { statusOf(id) shouldBe OrderStatus.CANCELLED }
        }
    }

    describe("순서·중복") {
        fun created(orderId: Long) = OrderCreatedEvent(
            orderId = orderId,
            memberId = 503,
            totalAmount = 10_000,
            orderLines = listOf(OrderCreatedEvent.OrderLineItem(1, "키보드", 1)),
            orderedAt = LocalDateTime.now(),
        )

        it("상태 변경이 생성보다 먼저 와도 재시도로 기다렸다가 반영한다 (토픽이 달라 순서 보장 없음)") {
            val orderId = 800_001L
            send(OrderTopics.STATUS_CHANGED, orderId, OrderStatusChangedEvent(orderId, OrderStatus.PAID, LocalDateTime.now()))
            Thread.sleep(700) // 첫 처리 실패(요약 없음) → 재시도 대기 중
            send(OrderTopics.CREATED, orderId, created(orderId))

            eventually(15.seconds) { statusOf(orderId) shouldBe OrderStatus.PAID }
        }

        it("같은 생성 이벤트가 두 번 와도 요약은 하나 (멱등)") {
            val orderId = 800_002L
            repeat(2) { send(OrderTopics.CREATED, orderId, created(orderId)) }
            send(OrderTopics.STATUS_CHANGED, orderId, OrderStatusChangedEvent(orderId, OrderStatus.PAID, LocalDateTime.now()))

            eventually(15.seconds) { statusOf(orderId) shouldBe OrderStatus.PAID }
            orderSummaryRepository.findAll().count { it.orderId == orderId } shouldBe 1
        }

        it("끝내 생성 이벤트가 오지 않는 상태 변경은 재시도 후 DLT 로 간다") {
            val orderId = 800_003L
            send(OrderTopics.STATUS_CHANGED, orderId, OrderStatusChangedEvent(orderId, OrderStatus.PAID, LocalDateTime.now()))

            eventually(30.seconds) {
                readKeys(kafka, OrderTopics.STATUS_CHANGED + ".dlt") shouldContain "$orderId"
            }
        }
    }
}) {
    companion object {
        fun readKeys(kafka: KafkaContainer, topic: String): List<String> {
            val props = mapOf<String, Any>(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG to "test-${UUID.randomUUID()}",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
            )
            KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
                consumer.subscribe(listOf(topic))
                val keys = mutableListOf<String>()
                val deadline = System.currentTimeMillis() + 3_000
                while (System.currentTimeMillis() < deadline) {
                    consumer.poll(Duration.ofMillis(300)).forEach { keys.add(it.key()) }
                }
                return keys
            }
        }
    }
}
