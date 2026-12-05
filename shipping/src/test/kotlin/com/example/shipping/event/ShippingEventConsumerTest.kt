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
 * 이벤트 구독 통합 테스트: 실제 Kafka(Testcontainers)에 결제 완료 이벤트(JSON)를 보내면
 * shipping 의 @KafkaListener 가 배송을 만드는지, 중복 이벤트·처리 불가 메시지를 어떻게 다루는지 확인한다.
 * (order 가 하는 발행을 테스트가 일반 KafkaProducer 로 대신 수행: 키 = orderId, 값 = JSON 문자열)
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class ShippingEventConsumerTest(
    private val shipmentRepository: ShipmentRepository,
    private val kafka: KafkaContainer,
) : DescribeSpec({

    val producer by lazy {
        KafkaProducer(
            mapOf<String, Any>(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers),
            StringSerializer(),
            StringSerializer(),
        )
    }

    beforeEach { shipmentRepository.deleteAll() }
    afterSpec { producer.close() }

    fun event(orderId: Long, receiverName: String = "홍길동") = """
        {"orderId":$orderId,"memberId":7,"totalAmount":120000,
         "orderLines":[{"productId":1,"quantity":2}],
         "receiverName":"$receiverName","receiverPhone":"010-1234-5678","address":"서울시 강남구"}
    """.trimIndent()

    fun publish(key: String, json: String) {
        producer.send(ProducerRecord(ShippingEventConsumer.TOPIC, key, json)).get()
    }

    fun publish(orderId: Long, receiverName: String = "홍길동") = publish(orderId.toString(), event(orderId, receiverName))

    describe("@KafkaListener: 결제 완료 이벤트 → 배송 시작") {
        it("이벤트의 받는 사람 정보로 배송(READY)을 만든다") {
            publish(orderId = 1001)

            eventually(30.seconds) {
                val shipment = shipmentRepository.findAll().singleOrNull { it.orderId == 1001L }.shouldNotBeNull()
                shipment.memberId shouldBe 7
                shipment.status shouldBe ShipmentStatus.READY
                shipment.receiverName shouldBe "홍길동"
                shipment.address shouldBe "서울시 강남구"
            }
        }

        it("같은 이벤트가 다시 와도 배송은 하나만 (멱등성)") {
            publish(orderId = 1002)
            publish(orderId = 1002)
            publish(orderId = 1003)

            eventually(30.seconds) {
                shipmentRepository.existsByOrderId(1003) shouldBe true
                shipmentRepository.existsByOrderId(1002) shouldBe true
            }
            shipmentRepository.findAll().count { it.orderId == 1002L } shouldBe 1
        }

        it("처리 중 실패하는 메시지는 재시도 후 DLT 로 격리되고, 다른 메시지는 정상 처리된다") {
            publish(orderId = 1004, receiverName = " ") // 받는 사람 이름이 비어 Shipment 생성 실패 (Poison Pill)
            publish(orderId = 1005)

            eventually(60.seconds) {
                shipmentRepository.existsByOrderId(1005) shouldBe true
                val dead = readTopic(kafka, DLT_TOPIC).singleOrNull { it.key() == "1004" }.shouldNotBeNull()
                dead.value() shouldContainJson "\"orderId\":1004"
                // DLT 메시지에는 실패 원인이 헤더로 붙는다
                dead.headers().map { it.key() } shouldContain "kafka_dlt-exception-message"
            }
            shipmentRepository.existsByOrderId(1004) shouldBe false
        }

        it("JSON 으로 읽을 수 없는 메시지는 재시도 없이 원본 그대로 DLT 로 간다") {
            publish("bad-1", "{not a json")
            publish(orderId = 1006)

            eventually(30.seconds) {
                shipmentRepository.existsByOrderId(1006) shouldBe true
                readTopic(kafka, DLT_TOPIC).map { it.value() } shouldContain "{not a json"
            }
        }
    }
}) {
    companion object {
        const val DLT_TOPIC = ShippingEventConsumer.TOPIC + KafkaConsumerConfig.DLT_SUFFIX

        private infix fun String.shouldContainJson(fragment: String) = contains(fragment) shouldBe true

        /** 토픽을 처음부터 끝까지 읽는다 */
        fun readTopic(kafka: KafkaContainer, topic: String, timeout: Duration = Duration.ofSeconds(5)): List<ConsumerRecord<String, String>> {
            val props = mapOf<String, Any>(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG to "test-${UUID.randomUUID()}",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
            )
            KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
                consumer.subscribe(listOf(topic))
                val records = mutableListOf<ConsumerRecord<String, String>>()
                val deadline = System.currentTimeMillis() + timeout.toMillis()
                while (System.currentTimeMillis() < deadline) {
                    val polled = consumer.poll(Duration.ofMillis(500))
                    polled.forEach { records.add(it) }
                    if (records.isNotEmpty() && polled.isEmpty) break
                }
                return records
            }
        }
    }
}
