package com.example.product.saga

import com.example.product.TestcontainersConfiguration
import com.example.product.domain.Product
import com.example.product.domain.ProductRepository
import com.example.product.domain.ProductStatus
import com.example.product.domain.StockDeductionRepository
import com.example.product.domain.StockDeductionResult
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.testcontainers.kafka.KafkaContainer
import java.time.Duration
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * 주문 SAGA 3단계 통합 테스트 (10.05): 결제 완료 이벤트 → 재고 차감 → 성공/실패 이벤트 발행.
 * payment 의 발행은 테스트가 일반 KafkaProducer 로 대신하고, 결과 토픽을 직접 읽어 확인한다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class StockSagaTest(
    private val productRepository: ProductRepository,
    private val stockDeductionRepository: StockDeductionRepository,
    private val kafka: KafkaContainer,
) : DescribeSpec({

    val producer by lazy {
        KafkaProducer(mapOf<String, Any>(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers), StringSerializer(), StringSerializer())
    }
    afterSpec { producer.close() }

    fun product(stock: Int, status: ProductStatus = ProductStatus.ON_SALE): Long =
        productRepository.save(Product("상품", "", 10_000, stock).apply { changeStatus(status) }).id!!

    fun stockOf(productId: Long) = productRepository.findById(productId).get().stockQuantity

    /** lines: 상품 ID to 수량 */
    fun publishPaymentCompleted(orderId: Long, vararg lines: Pair<Long, Int>) {
        val orderLines = lines.joinToString(",") { (id, qty) -> """{"productId":$id,"quantity":$qty}""" }
        val json = """{"orderId":$orderId,"memberId":7,"amount":30000,"orderLines":[$orderLines]}"""
        producer.send(ProducerRecord(SagaTopics.PAYMENT_COMPLETED, "$orderId", json)).get()
    }

    fun keysOf(topic: String) = readTopic(kafka, topic).map { it.key() }

    describe("결제 완료 이벤트 → 재고 차감") {
        it("모든 상품의 재고를 차감하고 재고 차감 성공 이벤트를 발행한다") {
            val a = product(stock = 10)
            val b = product(stock = 5)
            publishPaymentCompleted(5001, a to 2, b to 5)

            eventually(30.seconds) { keysOf(SagaTopics.STOCK_DECREASED) shouldContain "5001" }
            stockOf(a) shouldBe 8
            stockOf(b) shouldBe 0
            stockDeductionRepository.findById(5001).get().result shouldBe StockDeductionResult.DECREASED
        }

        it("한 상품이라도 재고가 부족하면 아무것도 차감하지 않고 실패 이벤트(이유 포함)를 발행한다") {
            val a = product(stock = 10)
            val b = product(stock = 1)
            publishPaymentCompleted(5002, a to 2, b to 3)

            eventually(30.seconds) {
                val failed = readTopic(kafka, SagaTopics.STOCK_DECREASE_FAILED).single { it.key() == "5002" }.value()
                failed shouldContain "재고가 부족합니다: 상품 $b"
                failed shouldContain "\"memberId\":7"
            }
            stockOf(a) shouldBe 10 // 전부 아니면 전무
            stockOf(b) shouldBe 1
            keysOf(SagaTopics.STOCK_DECREASED).contains("5002") shouldBe false
        }

        it("판매 중지·없는 상품도 실패 이벤트로 끝난다") {
            val stopped = product(stock = 10, status = ProductStatus.STOPPED)
            publishPaymentCompleted(5003, stopped to 1, 999_999L to 1)

            eventually(30.seconds) {
                val failed = readTopic(kafka, SagaTopics.STOCK_DECREASE_FAILED).single { it.key() == "5003" }.value()
                failed shouldContain "판매 중인 상품이 아닙니다"
                failed shouldContain "상품을 찾을 수 없습니다: 999999"
            }
        }

        it("같은 결제 완료 이벤트가 다시 와도 재고는 한 번만 차감 (멱등성)") {
            val a = product(stock = 10)
            repeat(3) { publishPaymentCompleted(5004, a to 3) }
            publishPaymentCompleted(5005, a to 1) // 뒤 메시지까지 처리됐는지 확인용

            eventually(30.seconds) { keysOf(SagaTopics.STOCK_DECREASED) shouldContain "5005" }
            stockOf(a) shouldBe 6 // 10 - 3 - 1
            keysOf(SagaTopics.STOCK_DECREASED).count { it == "5004" } shouldBe 1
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
