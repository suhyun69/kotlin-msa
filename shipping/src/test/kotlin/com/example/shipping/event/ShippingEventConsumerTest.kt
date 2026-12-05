package com.example.shipping.event

import com.example.shipping.TestcontainersConfiguration
import com.example.shipping.domain.ShipmentRepository
import com.example.shipping.domain.ShipmentStatus
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cloud.stream.function.StreamBridge
import org.springframework.context.annotation.Import
import org.testcontainers.kafka.KafkaContainer
import java.time.Duration
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * 이벤트 구독 통합 테스트: 실제 Kafka(Testcontainers)에 결제 완료 이벤트를 보내면
 * shipping 이 배송을 만드는지, 중복 이벤트·처리 불가 메시지를 어떻게 다루는지 확인한다.
 * (07.04 에서 order 가 하는 발행을 테스트가 StreamBridge 로 대신 수행)
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class ShippingEventConsumerTest(
    private val streamBridge: StreamBridge,
    private val shipmentRepository: ShipmentRepository,
    private val kafka: KafkaContainer,
) : DescribeSpec({

    beforeEach { shipmentRepository.deleteAll() }

    fun event(orderId: Long, receiverName: String = "홍길동") = mapOf(
        "orderId" to orderId,
        "memberId" to 7,
        "totalAmount" to 120_000,
        "orderLines" to listOf(mapOf("productId" to 1, "quantity" to 2)),
        "receiverName" to receiverName,
        "receiverPhone" to "010-1234-5678",
        "address" to "서울시 강남구",
    )

    fun publish(event: Map<String, Any>) = streamBridge.send(TOPIC, event) shouldBe true

    describe("onOrderPaid: 결제 완료 이벤트 → 배송 시작") {
        it("이벤트의 받는 사람 정보로 배송(READY)을 만든다") {
            publish(event(orderId = 1001))

            eventually(30.seconds) {
                val shipment = shipmentRepository.findAll().singleOrNull { it.orderId == 1001L }.shouldNotBeNull()
                shipment.memberId shouldBe 7
                shipment.status shouldBe ShipmentStatus.READY
                shipment.receiverName shouldBe "홍길동"
                shipment.address shouldBe "서울시 강남구"
            }
        }

        it("같은 이벤트가 다시 와도 배송은 하나만 (멱등성)") {
            publish(event(orderId = 1002))
            publish(event(orderId = 1002))
            publish(event(orderId = 1003)) // 뒤 메시지까지 처리됐는지 확인용

            eventually(30.seconds) {
                shipmentRepository.existsByOrderId(1003) shouldBe true
            }
            shipmentRepository.findAll().count { it.orderId == 1002L } shouldBe 1
        }

        it("처리할 수 없는 메시지는 재시도 후 DLQ 로 격리되고, 뒤 메시지는 정상 처리된다") {
            publish(event(orderId = 1004, receiverName = " ")) // 받는 사람 이름이 비어 Shipment 생성 실패 (Poison Pill)
            publish(event(orderId = 1005))

            eventually(60.seconds) {
                shipmentRepository.existsByOrderId(1005) shouldBe true
            }
            shipmentRepository.existsByOrderId(1004) shouldBe false
            readTopic(kafka, DLQ_TOPIC).map { it.contains("\"orderId\":1004") } shouldContain true
        }
    }
}) {
    companion object {
        const val TOPIC = "ecommerce.orders.paid"
        const val DLQ_TOPIC = "error.ecommerce.orders.paid.shipping-service-group"

        /** 토픽을 처음부터 읽어 메시지(JSON 문자열) 목록을 돌려준다 */
        fun readTopic(kafka: KafkaContainer, topic: String, timeout: Duration = Duration.ofSeconds(10)): List<String> {
            val props = mapOf(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG to "test-${UUID.randomUUID()}",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
            )
            KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
                consumer.subscribe(listOf(topic))
                val messages = mutableListOf<String>()
                val deadline = System.currentTimeMillis() + timeout.toMillis()
                while (System.currentTimeMillis() < deadline && messages.isEmpty()) {
                    consumer.poll(Duration.ofMillis(500)).forEach { messages.add(it.value()) }
                }
                return messages
            }
        }
    }
}
