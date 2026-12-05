package com.example.shipping.event

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.example.shipping.TestcontainersConfiguration
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.slf4j.LoggerFactory
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cloud.function.context.FunctionCatalog
import org.springframework.cloud.stream.function.StreamBridge
import org.springframework.context.annotation.Import
import org.springframework.core.env.Environment
import kotlin.time.Duration.Companion.seconds

/**
 * Spring Cloud Stream 통합 테스트: 실제 Kafka(Testcontainers)에 이벤트를 보내면
 * 바인딩된 onOrderPaid 함수가 받는지 검증한다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class ShippingEventConsumerTest(
    private val streamBridge: StreamBridge,
    private val functionCatalog: FunctionCatalog,
    private val environment: Environment,
) : DescribeSpec({

    // 컨슈머의 로그를 메모리에 모아 "받았는지" 확인
    val appender = ListAppender<ILoggingEvent>().apply { start() }
    (LoggerFactory.getLogger(ShippingEventConsumer::class.java) as Logger).addAppender(appender)

    describe("onOrderPaid 바인딩") {
        it("함수 Bean 이 등록되고, 설정으로 ecommerce.orders.paid 토픽에 연결된다") {
            (functionCatalog.lookup<Any>("onOrderPaid") != null) shouldBe true
            environment.getProperty("spring.cloud.stream.bindings.onOrderPaid-in-0.destination") shouldBe "ecommerce.orders.paid"
            environment.getProperty("spring.cloud.stream.bindings.onOrderPaid-in-0.group") shouldBe "shipping-service-group"
        }

        it("토픽에 발행된 OrderPaidEvent(JSON)를 받아 처리한다") {
            // 07.04 에서 order 서비스가 할 발행을 테스트에서 대신 수행 (StreamBridge: 토픽 이름으로 바로 전송)
            streamBridge.send("ecommerce.orders.paid", OrderPaidEvent(orderId = 1001, memberId = 7)) shouldBe true

            eventually(30.seconds) {
                appender.list.map { it.formattedMessage } shouldContain
                    "OrderPaidEvent received: OrderPaidEvent(orderId=1001, memberId=7)"
            }
        }
    }
})
