package com.example.payment.saga

import com.example.payment.TestcontainersConfiguration
import com.example.payment.domain.PaymentRepository
import com.example.payment.domain.PaymentStatus
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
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
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.testcontainers.kafka.KafkaContainer
import java.time.Duration
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * SAGA 보상 트랜잭션 통합 테스트 (10.04): 재고 차감 실패 이벤트가 오면 결제가 취소(환불)된다.
 * product 의 발행(10.05)은 테스트가 일반 KafkaProducer 로 대신한다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class PaymentCompensationTest(
    private val mockMvc: MockMvc,
    private val paymentRepository: PaymentRepository,
    private val kafka: KafkaContainer,
) : DescribeSpec({

    val producer by lazy {
        KafkaProducer(mapOf<String, Any>(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers), StringSerializer(), StringSerializer())
    }
    afterSpec { producer.close() }

    fun pay(orderId: Long) = mockMvc.post("/api/v1/payments") {
        header("X-Member-Id", 7)
        contentType = MediaType.APPLICATION_JSON
        content = """{"orderId":$orderId,"amount":50000,"method":"CARD"}"""
    }.andExpect { status { isCreated() } }

    fun publishStockDecreaseFailed(orderId: Long) {
        val json = """{"orderId":$orderId,"memberId":7,"reason":"재고가 부족합니다","orderLines":[{"productId":1,"quantity":2}]}"""
        producer.send(ProducerRecord(SagaTopics.STOCK_DECREASE_FAILED, "$orderId", json)).get()
    }

    fun statusesOf(orderId: Long) = paymentRepository.findAll().filter { it.orderId == orderId }.map { it.status }

    describe("재고 차감 실패 → 결제 취소(환불)") {
        it("승인된 결제가 취소된다") {
            pay(orderId = 3001)
            publishStockDecreaseFailed(3001)

            eventually(15.seconds) { statusesOf(3001) shouldBe listOf(PaymentStatus.CANCELLED) }
        }

        it("같은 실패 이벤트가 여러 번 와도 환불은 한 번 (멱등성)") {
            pay(orderId = 3002)
            repeat(3) { publishStockDecreaseFailed(3002) }
            publishStockDecreaseFailed(3003) // 뒤 메시지까지 처리됐는지 확인용 (결제 없음 → DLT)

            eventually(30.seconds) {
                readKeys(kafka, SagaTopics.STOCK_DECREASE_FAILED + ".dlt") shouldContain "3003"
            }
            statusesOf(3002) shouldBe listOf(PaymentStatus.CANCELLED) // 중복 이벤트는 예외 없이 건너뜀 (DLT 로 가지 않음)
            readKeys(kafka, SagaTopics.STOCK_DECREASE_FAILED + ".dlt").count { it == "3002" } shouldBe 0
        }

        it("결제가 없는 주문의 실패 이벤트는 재시도 후 DLT 로 (이상 상황 확인용)") {
            publishStockDecreaseFailed(3004)
            eventually(30.seconds) {
                readKeys(kafka, SagaTopics.STOCK_DECREASE_FAILED + ".dlt") shouldContain "3004"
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
