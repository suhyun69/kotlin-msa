package com.example.order.outbox

import com.example.order.awaitAsync
import com.example.order.FakeProductService
import com.example.order.TestcontainersConfiguration
import com.example.order.api.CreateOrderRequest
import com.example.order.api.OrderItemRequest
import com.example.order.event.OrderTopics
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.transaction.IllegalTransactionStateException
import org.testcontainers.kafka.KafkaContainer
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * 트랜잭셔널 아웃박스 통합 테스트 (11.04): 주문과 이벤트가 한 트랜잭션으로 outbox 에 저장되고,
 * 실제 Debezium(Testcontainers)이 그 행을 Kafka 로 발행하는지 확인한다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class OutboxTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val outbox: Outbox,
    private val outboxEventRepository: OutboxEventRepository,
    private val outboxCleaner: OutboxCleaner,
    private val kafka: KafkaContainer,
) : DescribeSpec({

    beforeEach {
        FakeProductService.clear()
        FakeProductService.register(id = 1, name = "키보드", price = 50_000, stockQuantity = 10)
    }

    fun createOrder(): Long {
        val body = mockMvc.post("/api/v1/orders") {
            header("X-Member-Id", 7)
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

    fun outboxOf(orderId: Long) = outboxEventRepository.findAll().filter { it.aggregateId == "$orderId" }.sortedBy { it.createdAt }

    describe("주문 → outbox") {
        it("주문을 만들면 같은 트랜잭션으로 생성 이벤트가 outbox 에 저장된다") {
            val orderId = createOrder()

            val event = outboxOf(orderId).single()
            event.aggregateType shouldBe "Order"
            event.eventType shouldBe "OrderCreated"
            event.topic shouldBe OrderTopics.CREATED
            jsonMapper.readTree(event.payload)["orderId"].asLong() shouldBe orderId
        }

        it("Debezium 이 outbox 행을 그 토픽으로 발행한다 (키 = orderId, 값 = payload 그대로, 헤더 = 이벤트 종류)") {
            val orderId = createOrder()
            val saved = outboxOf(orderId).single()

            eventually(30.seconds) {
                val record = readTopic(kafka, OrderTopics.CREATED).singleOrNull { it.key() == "$orderId" }.shouldNotBeNull()
                record.value() shouldBe saved.payload
                record.headers().lastHeader("eventType").value().decodeToString() shouldBe "OrderCreated"
                record.headers().lastHeader("aggregateType").value().decodeToString() shouldBe "Order"
            }
        }

        it("한 트랜잭션의 이벤트 여러 개는 저장 순서대로 (결제 완료 → 상태 변경 + 배송용 결제 완료)") {
            val orderId = createOrder()
            mockMvc.patch("/api/v1/admin/orders/$orderId/status") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"status":"PAID"}"""
            }.andExpect { status { isNoContent() } }

            outboxOf(orderId).map { it.eventType } shouldContainExactly listOf("OrderCreated", "OrderStatusChanged", "OrderPaid")
        }

        it("실패해 롤백된 변경(409)은 outbox 에도 남지 않는다") {
            val orderId = createOrder()
            mockMvc.post("/api/v1/orders/$orderId/cancel") { header("X-Member-Id", 7) }.andExpect { status { isNoContent() } }
            val before = outboxOf(orderId).size
            mockMvc.patch("/api/v1/admin/orders/$orderId/status") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"status":"PAID"}"""
            }.andExpect { status { isConflict() } }

            outboxOf(orderId).size shouldBe before
            outboxOf(orderId).filter { it.eventType == "OrderPaid" }.shouldBeEmpty()
        }

        it("트랜잭션 밖에서는 outbox 에 넣을 수 없다 (비즈니스 데이터와 따로 저장되는 실수 방지)") {
            shouldThrow<IllegalTransactionStateException> { outbox.put("test.outbox", 1, mapOf("a" to 1)) }
        }
    }

    describe("outbox 정리") {
        it("보관 기간(7일)이 지난 행만 지운다") {
            val old = outboxEventRepository.save(OutboxEvent("Order", "910001", "Test", "test.outbox.cleanup", "{}", LocalDateTime.now().minusDays(8)))
            val recent = outboxEventRepository.save(OutboxEvent("Order", "910002", "Test", "test.outbox.cleanup", "{}", LocalDateTime.now().minusDays(1)))

            outboxCleaner.deleteOldEvents()

            outboxEventRepository.existsById(old.id!!) shouldBe false
            outboxEventRepository.existsById(recent.id!!) shouldBe true
        }
    }
}) {
    companion object {
        fun readTopic(kafka: KafkaContainer, topic: String): List<ConsumerRecord<String, String>> {
            val props = mapOf<String, Any>(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG to "test-${UUID.randomUUID()}",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
            )
            KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
                consumer.subscribe(listOf(topic))
                val records = mutableListOf<ConsumerRecord<String, String>>()
                val deadline = System.currentTimeMillis() + 3_000
                while (System.currentTimeMillis() < deadline) {
                    consumer.poll(Duration.ofMillis(300)).forEach { records.add(it) }
                }
                return records
            }
        }
    }
}
