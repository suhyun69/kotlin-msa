package com.example.order.event

import com.example.order.awaitAsync
import com.example.order.FakeProductService
import com.example.order.TestcontainersConfiguration
import com.example.order.api.CreateOrderRequest
import com.example.order.api.OrderItemRequest
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.AdminClientConfig
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.testcontainers.kafka.KafkaContainer
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.util.UUID

/**
 * 이벤트 발행 통합 테스트: 주문을 결제 완료(PAID)로 바꾸면
 * 실제 Kafka(Testcontainers)의 ecommerce.orders.paid 토픽에 OrderPaidEvent 가 도착하는지 확인한다.
 * (shipping 대신 테스트가 KafkaConsumer 로 직접 구독)
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTracing // 17.04: 아웃박스에 traceparent 가 저장·발행되는지 확인 (테스트에서는 기본으로 추적이 꺼져 있음)
class OrderEventPublishTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val kafka: KafkaContainer,
) : DescribeSpec({

    beforeEach {
        FakeProductService.clear()
        FakeProductService.register(id = 1, name = "키보드", price = 50_000, stockQuantity = 10)
        FakeProductService.register(id = 2, name = "마우스", price = 20_000, stockQuantity = 10)
    }

    fun createOrder(traceparent: String? = null): Long {
        val body = mockMvc.post("/api/v1/orders") {
            header("X-Member-Id", 7)
            traceparent?.let { header("traceparent", it) }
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
        }.awaitAsync().andReturn().response.contentAsString
        return jsonMapper.readTree(body)["id"].asLong()
    }

    fun changeStatus(orderId: Long, status: String, traceparent: String? = null) = mockMvc.patch("/api/v1/admin/orders/$orderId/status") {
        traceparent?.let { header("traceparent", it) }
        contentType = MediaType.APPLICATION_JSON
        content = """{"status":"$status"}"""
    }

    /** 발행된 메시지: Kafka 키 + 헤더(이름 → 값) + JSON 값 */
    data class Received(val key: String?, val headers: Map<String, String?>, val event: JsonNode)

    /** 토픽을 처음부터 읽어 orderId 가 일치하는 이벤트를 찾는다 (최대 [timeout]) */
    fun findEvent(orderId: Long, timeout: Duration = Duration.ofSeconds(15), topic: String = OrderTopics.PAID): List<Received> {
        val props = mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to "test-${UUID.randomUUID()}",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
        )
        KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
            consumer.subscribe(listOf(topic))
            val found = mutableListOf<Received>()
            val deadline = System.currentTimeMillis() + timeout.toMillis()
            while (System.currentTimeMillis() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach { record ->
                    val event = jsonMapper.readTree(record.value())
                    if (event["orderId"].asLong() == orderId) {
                        found.add(Received(record.key(), record.headers().associate { it.key() to it.value()?.decodeToString() }, event))
                    }
                }
                if (found.isNotEmpty()) break
            }
            return found
        }
    }

    describe("OrderPaidEvent 발행") {
        it("주문이 PAID 가 되면 ecommerce.orders.paid 토픽에 결제 완료 이벤트가 발행된다") {
            val orderId = createOrder()
            changeStatus(orderId, "PAID").andExpect { status { isNoContent() } }

            val received = findEvent(orderId).firstOrNull().shouldNotBeNull()
            // 파티셔닝 키 = orderId (같은 주문의 이벤트는 같은 파티션 → 순서 보장)
            received.key shouldBe orderId.toString()
            // 발행자 클래스 이름(__TypeId__)을 헤더로 노출하지 않는다 (구독자는 자기 클래스로 받음)
            received.headers.keys shouldNotContain "__TypeId__"
            val event = received.event
            event["memberId"].asLong() shouldBe 7
            event["totalAmount"].asLong() shouldBe 120_000
            event["orderLines"].size() shouldBe 2
            event["orderLines"][0]["productId"].asLong() shouldBe 1
            event["orderLines"][0]["quantity"].asInt() shouldBe 2
            event["receiverName"].asString() shouldBe "홍길동"
            event["address"].asString() shouldBe "서울시 강남구"
        }

        it("토픽은 발행하는 order 가 파티션 3개로 만든다 (KafkaAdmin + NewTopic)") {
            AdminClient.create(mapOf(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers)).use { admin ->
                val topic = admin.describeTopics(listOf(OrderTopics.PAID)).allTopicNames().get()[OrderTopics.PAID]
                topic.shouldNotBeNull().partitions().size shouldBe 3
            }
        }

        it("결제 전에 배송지를 바꾸면 이벤트에는 바뀐 배송지가 실린다 (shipping 이 그 주소로 배송 생성)") {
            val orderId = createOrder()
            mockMvc.patch("/api/v1/orders/$orderId/shipping-info") {
                header("X-Member-Id", 7)
                contentType = MediaType.APPLICATION_JSON
                content = """{"receiverName":"김철수","receiverPhone":"010-9999-8888","address":"부산시 해운대구"}"""
            }.andExpect { status { isNoContent() } }
            changeStatus(orderId, "PAID").andExpect { status { isNoContent() } }

            val event = findEvent(orderId).firstOrNull().shouldNotBeNull().event
            event["receiverName"].asString() shouldBe "김철수"
            event["address"].asString() shouldBe "부산시 해운대구"
        }

        it("요청의 traceId 가 아웃박스를 거쳐 Kafka 헤더 traceparent 로 나간다 (17.04)") {
            // suspend 컨트롤러 → Dispatchers.IO 에서 저장해도 같은 traceId (Context Propagation)
            val createTrace = "0af7651916cd43dd8448eb211c80319c"
            val created = createOrder(traceparent = "00-$createTrace-b7ad6b7169203331-01")
            findEvent(created, topic = OrderTopics.CREATED).first().headers["traceparent"]!! shouldMatch "00-$createTrace-[0-9a-f]{16}-01"

            val payTrace = "4bf92f3577b34da6a3ce929d0e0e4736"
            changeStatus(created, "PAID", traceparent = "00-$payTrace-00f067aa0ba902b7-01").andExpect { status { isNoContent() } }
            findEvent(created).first().headers["traceparent"]!! shouldMatch "00-$payTrace-[0-9a-f]{16}-01"
        }

        it("PAID 가 아닌 상태 변경(취소)이나 실패한 변경(409)은 발행하지 않는다") {
            val cancelled = createOrder()
            changeStatus(cancelled, "CANCELLED").andExpect { status { isNoContent() } }
            changeStatus(cancelled, "PAID").andExpect { status { isConflict() } } // 롤백 → outbox 에도 기록되지 않음

            findEvent(cancelled, timeout = Duration.ofSeconds(3)).shouldBeEmpty()
        }
    }
})
