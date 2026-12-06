package com.example.order.saga

import com.example.order.awaitAsync
import com.example.order.FakeProductService
import com.example.order.TestcontainersConfiguration
import com.example.order.api.CreateOrderRequest
import com.example.order.api.OrderItemRequest
import com.example.order.domain.OrderRepository
import com.example.order.domain.OrderStatus
import com.example.order.event.OrderTopics
import com.example.order.query.OrderSummaryRepository
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.testcontainers.kafka.KafkaContainer
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * 주문 SAGA 마지막 단계 통합 테스트 (10.05): 재고 차감 성공 → 주문 확정(PAID), 결제 거절 → 주문 취소.
 * product·payment 의 발행은 테스트가 일반 KafkaProducer 로 대신한다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class OrderSagaTest(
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

    fun publish(topic: String, orderId: Long, json: String) {
        producer.send(ProducerRecord(topic, "$orderId", json)).get()
    }

    fun publishStockDecreased(orderId: Long) = publish(SagaTopics.STOCK_DECREASED, orderId, """{"orderId":$orderId,"memberId":701}""")

    fun order(orderId: Long) = orderRepository.findByIdOrNull(orderId).shouldNotBeNull()

    describe("재고 차감 성공 → 주문 확정") {
        it("주문이 PAID 가 되고, 배송용 결제 완료 이벤트와 목록(읽기 모델)도 갱신된다") {
            val id = createOrder(memberId = 701)
            publishStockDecreased(id)

            eventually(15.seconds) { order(id).status shouldBe OrderStatus.PAID }
            eventually(15.seconds) {
                orderSummaryRepository.findByIdOrNull(id)?.status shouldBe OrderStatus.PAID
                readKeys(kafka, OrderTopics.PAID) shouldContain "$id"
            }
        }

        it("같은 이벤트가 다시 와도 확정은 한 번 (배송 이벤트도 한 번)") {
            val id = createOrder(memberId = 702)
            repeat(3) { publishStockDecreased(id) }
            val next = createOrder(memberId = 702)
            publishStockDecreased(next) // 뒤 메시지까지 처리됐는지 확인용

            eventually(15.seconds) { order(next).status shouldBe OrderStatus.PAID }
            order(id).status shouldBe OrderStatus.PAID
            readKeys(kafka, OrderTopics.PAID).count { it == "$id" } shouldBe 1
        }

        it("이미 취소된 주문이면 확정하지 않고 재시도 후 DLT 로 (수동 확인 대상)") {
            val id = createOrder(memberId = 703)
            mockMvc.post("/api/v1/orders/$id/cancel") { header("X-Member-Id", 703) }.andExpect { status { isNoContent() } }
            publishStockDecreased(id)

            eventually(30.seconds) { readKeys(kafka, SagaTopics.STOCK_DECREASED + ".dlt") shouldContain "$id" }
            order(id).status shouldBe OrderStatus.CANCELLED
        }
    }

    describe("결제 거절 → 주문 취소") {
        it("주문이 결제 거절 사유와 함께 취소된다") {
            val id = createOrder(memberId = 704)
            publish(SagaTopics.PAYMENT_FAILED, id, """{"orderId":$id,"memberId":704,"reason":"한도 초과"}""")

            eventually(15.seconds) {
                order(id).status shouldBe OrderStatus.CANCELLED
                order(id).cancelReason shouldBe "한도 초과"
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
