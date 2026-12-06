package com.example.payment.saga

import com.example.payment.TestcontainersConfiguration
import com.example.payment.domain.PaymentRepository
import com.example.payment.domain.PaymentStatus
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.string.shouldNotContain
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.testcontainers.kafka.KafkaContainer
import java.time.Duration
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * 주문 SAGA 2단계 통합 테스트 (10.05): 주문 생성 이벤트 → 결제 → 결제 완료/실패 이벤트 발행.
 * order 의 발행은 테스트가 일반 KafkaProducer 로 대신하고, 결과 토픽을 직접 읽어 확인한다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureTracing // 17.04: 받은 traceparent 를 이어받는지 확인 (테스트에서는 기본으로 추적이 꺼져 있음)
class PaymentSagaTest(
    private val paymentRepository: PaymentRepository,
    private val registry: KafkaListenerEndpointRegistry,
    private val kafka: KafkaContainer,
) : DescribeSpec({

    val producer by lazy {
        KafkaProducer(mapOf<String, Any>(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers), StringSerializer(), StringSerializer())
    }

    beforeSpec {
        // 리스너는 latest 로 시작하므로 파티션을 받은 뒤에 발행한다 (그 전 메시지는 건너뜀)
        val container = registry.allListenerContainers.single { SagaTopics.ORDER_CREATED in it.containerProperties.topics.orEmpty() }
        eventually(30.seconds) { container.assignedPartitions.orEmpty().isNotEmpty() shouldBe true }
    }
    afterSpec { producer.close() }

    fun publishOrderCreated(orderId: Long, totalAmount: Long, traceparent: String? = null) {
        val json = """
            {"orderId":$orderId,"memberId":7,"totalAmount":$totalAmount,
             "orderLines":[{"productId":1,"productName":"키보드","quantity":2}],"orderedAt":"2026-12-05T10:00:00"}
        """.trimIndent()
        val record = ProducerRecord(SagaTopics.ORDER_CREATED, "$orderId", json)
        traceparent?.let { record.headers().add("traceparent", it.toByteArray()) }
        producer.send(record).get()
    }

    fun statusesOf(orderId: Long) = paymentRepository.findAll().filter { it.orderId == orderId }.map { it.status }

    describe("주문 생성 이벤트 → 결제") {
        it("승인되면 결제(APPROVED)를 저장하고 결제 완료 이벤트(차감할 상품·수량 포함)를 발행한다") {
            publishOrderCreated(orderId = 4001, totalAmount = 50_000)

            eventually(30.seconds) {
                statusesOf(4001) shouldBe listOf(PaymentStatus.APPROVED)
                val completed = readTopic(kafka, SagaTopics.PAYMENT_COMPLETED).single { it.key() == "4001" }.value()
                completed shouldContain "\"amount\":50000"
                completed shouldContain "\"orderLines\":[{\"productId\":1,\"quantity\":2}]"
            }
        }

        it("PG 가 거절하면 실패(FAILED)를 기록하고 결제 실패 이벤트를 발행한다") {
            publishOrderCreated(orderId = 4002, totalAmount = 20_000_000) // 모의 PG 한도 1,000만 원 초과

            eventually(30.seconds) {
                statusesOf(4002) shouldBe listOf(PaymentStatus.FAILED)
                readTopic(kafka, SagaTopics.PAYMENT_FAILED).single { it.key() == "4002" }.value() shouldContain "\"reason\":"
            }
            readTopic(kafka, SagaTopics.PAYMENT_COMPLETED).map { it.key() }.contains("4002") shouldBe false
        }

        it("같은 주문 생성 이벤트가 다시 와도 결제·발행은 한 번 (멱등성)") {
            repeat(3) { publishOrderCreated(orderId = 4003, totalAmount = 30_000) }
            publishOrderCreated(orderId = 4004, totalAmount = 30_000) // 뒤 메시지까지 처리됐는지 확인용

            eventually(30.seconds) {
                readTopic(kafka, SagaTopics.PAYMENT_COMPLETED).map { it.key() } shouldContain "4004"
            }
            statusesOf(4003) shouldBe listOf(PaymentStatus.APPROVED)
            readTopic(kafka, SagaTopics.PAYMENT_COMPLETED).count { it.key() == "4003" } shouldBe 1
        }

        it("메시지 헤더의 traceparent 를 이어받아, 발행하는 결제 완료 이벤트에도 같은 traceId 를 싣는다 (17.04)") {
            val traceId = "4bf92f3577b34da6a3ce929d0e0e4736"
            val parentSpanId = "00f067aa0ba902b7"
            publishOrderCreated(orderId = 4005, totalAmount = 10_000, traceparent = "00-$traceId-$parentSpanId-01")

            eventually(30.seconds) {
                val header = readTopic(kafka, SagaTopics.PAYMENT_COMPLETED).single { it.key() == "4005" }
                    .headers().lastHeader("traceparent").value().decodeToString()
                header shouldMatch "00-$traceId-[0-9a-f]{16}-01"
                header shouldNotContain parentSpanId // 같은 추적 안의 새 스팬 (리스너 처리)
            }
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
