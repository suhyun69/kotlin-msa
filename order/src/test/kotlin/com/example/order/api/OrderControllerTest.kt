package com.example.order.api

import com.example.order.awaitAsync
import com.example.order.FakeProductService
import com.example.order.TestcontainersConfiguration
import com.example.order.domain.OrderRepository
import com.example.order.domain.OrderStatus
import com.example.order.query.OrderSummary
import com.example.order.query.OrderSummaryRepository
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDateTime

/** 통합 테스트: X-Member-Id 헤더(게이트웨이가 넣어 주는 값)로 회원을 구분한다. */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMetrics // 18.02: 테스트에서도 /actuator/prometheus 를 띄운다 (기본은 테스트에서 메트릭 내보내기 꺼짐)
class OrderControllerTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val orderRepository: OrderRepository,
    private val orderSummaryRepository: OrderSummaryRepository,
) : DescribeSpec({

    beforeEach {
        orderRepository.deleteAll()
        // order_summaries 는 지우지 않는다: 지우면 이미 날아간 상태 변경 이벤트가 요약 행을 못 찾아 재시도에 빠진다
        // product-service(가짜)에 판매 중인 상품 등록
        FakeProductService.clear()
        FakeProductService.register(id = 1, name = "키보드", price = 50_000, stockQuantity = 10)
        FakeProductService.register(id = 2, name = "마우스", price = 20_000, stockQuantity = 10)
    }

    val request = CreateOrderRequest(
        items = listOf(
            OrderItemRequest(productId = 1, productName = "키보드", unitPrice = 50_000, quantity = 2),
            OrderItemRequest(productId = 2, productName = "마우스", unitPrice = 20_000, quantity = 1),
        ),
        receiverName = "홍길동",
        receiverPhone = "010-1234-5678",
        address = "서울시 강남구",
    )

    fun createOrder(memberId: Long): Long {
        val body = mockMvc.post("/api/v1/orders") {
            header("X-Member-Id", memberId)
            contentType = MediaType.APPLICATION_JSON
            content = jsonMapper.writeValueAsString(request)
        }.awaitAsync().andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return jsonMapper.readTree(body)["id"].asLong()
    }

    fun getStatus(memberId: Long, orderId: Long): String {
        val body = mockMvc.get("/api/v1/orders/$orderId") { header("X-Member-Id", memberId) }
            .andReturn().response.contentAsString
        return jsonMapper.readTree(body)["status"].asString()
    }

    fun changeStatus(orderId: Long, status: String) =
        mockMvc.patch("/api/v1/admin/orders/$orderId/status") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"status":"$status"}"""
        }

    fun prometheus(): String = mockMvc.get("/actuator/prometheus")
        .andExpect { status { isOk() } }.andReturn().response.contentAsString

    /** orders_placed_total{application="order-service",...} 값 */
    fun ordersPlaced(): Double =
        Regex("""^orders_placed_total\{[^}]*application="order-service"[^}]*} (\S+)$""", RegexOption.MULTILINE)
            .find(prometheus())!!.groupValues[1].toDouble()

    describe("메트릭 (GET /actuator/prometheus, 18.02)") {
        it("JVM·HTTP 같은 기본 메트릭이 Prometheus 형식으로, 모두 서비스 이름 레이블을 달고 나온다") {
            createOrder(memberId = 1)

            val text = prometheus()
            text shouldContain "jvm_memory_used_bytes{"
            text shouldContain "http_server_requests_seconds_count{"
            text shouldContain "uri=\"/api/v1/orders\""
            text shouldContain "application=\"order-service\""
        }

        it("주문이 커밋되면 orders_placed_total 이 1 늘고, 실패한 주문(409)은 세지 않는다") {
            val before = ordersPlaced()

            createOrder(memberId = 1)
            ordersPlaced() shouldBe before + 1

            mockMvc.post("/api/v1/orders") {
                header("X-Member-Id", 1)
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(request.copy(items = listOf(request.items[0].copy(quantity = 999))))
            }.awaitAsync().andExpect { status { isConflict() } }
            ordersPlaced() shouldBe before + 1
        }
    }

    describe("주문 생성 (POST /api/v1/orders)") {
        it("명령 응답은 새 주문 ID 와 Location 만 (201), 내용은 조회 API 로 확인한다") {
            val body = mockMvc.post("/api/v1/orders") {
                header("X-Member-Id", 7)
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(request)
            }.awaitAsync().andExpect {
                status { isCreated() }
                jsonPath("$.status") { doesNotExist() } // 주문 내용은 싣지 않는다
            }.andReturn().response
            val id = jsonMapper.readTree(body.contentAsString)["id"].asLong()
            body.getHeader("Location") shouldBe "/api/v1/orders/$id"

            mockMvc.get("/api/v1/orders/$id") { header("X-Member-Id", 7) }.andExpect {
                jsonPath("$.memberId") { value(7) }
                jsonPath("$.status") { value("CREATED") }
                jsonPath("$.totalAmount") { value(120_000) }
                jsonPath("$.items.length()") { value(2) }
                jsonPath("$.items[0].amount") { value(100_000) }
            }
        }

        it("빈 주문은 400") {
            mockMvc.post("/api/v1/orders") {
                header("X-Member-Id", 7)
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(request.copy(items = emptyList()))
            }.awaitAsync().andExpect { status { isBadRequest() } }
        }

        it("없는 상품을 주문하면 400 (product-service 가 404)") {
            FakeProductService.clear()
            mockMvc.post("/api/v1/orders") {
                header("X-Member-Id", 7)
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(request)
            }.awaitAsync().andExpect {
                status { isBadRequest() }
                jsonPath("$.detail") { value("존재하지 않는 상품입니다: 1") }
            }
        }

        it("재고보다 많이 주문하면 409") {
            FakeProductService.register(id = 1, name = "키보드", price = 50_000, stockQuantity = 1)
            mockMvc.post("/api/v1/orders") {
                header("X-Member-Id", 7)
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(request) // 키보드 2개
            }.awaitAsync().andExpect {
                status { isConflict() }
                jsonPath("$.detail") { value("재고가 부족합니다: 키보드 (재고 1, 주문 2)") }
            }
        }

        it("판매 중지된 상품은 409") {
            FakeProductService.register(id = 2, name = "마우스", price = 20_000, stockQuantity = 10, status = "STOPPED")
            mockMvc.post("/api/v1/orders") {
                header("X-Member-Id", 7)
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(request)
            }.awaitAsync().andExpect { status { isConflict() } }
        }

        it("X-Member-Id 헤더가 없으면(게이트웨이 우회) 401") {
            mockMvc.post("/api/v1/orders") {
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(request)
            }.awaitAsync().andExpect { status { isUnauthorized() } }
        }
    }

    describe("내 주문 목록 (읽기 모델 order_summaries)") {
        fun summary(orderId: Long, memberId: Long, orderedAt: LocalDateTime, status: OrderStatus = OrderStatus.CREATED) =
            OrderSummary(orderId, memberId, "키보드", 2, 120_000, status, orderedAt)

        // 읽기 모델을 직접 채워 조회 쪽만 검증한다. (다른 테스트가 만든 주문은 프로젝터가 비동기로 채우므로
        // 겹치지 않는 회원·주문 ID 를 쓴다. 프로젝터 자체는 OrderProjectorTest)
        it("읽기 모델에서 내 주문만 최신순으로, 요약 필드만 돌려준다") {
            val now = LocalDateTime.now()
            orderSummaryRepository.saveAll(
                listOf(
                    summary(orderId = 900_101, memberId = 9001, orderedAt = now.minusMinutes(10)),
                    summary(orderId = 900_102, memberId = 9001, orderedAt = now, status = OrderStatus.PAID),
                    summary(orderId = 900_103, memberId = 9002, orderedAt = now),
                ),
            )

            mockMvc.get("/api/v1/orders") { header("X-Member-Id", 9001) }.andExpect {
                jsonPath("$.length()") { value(2) }
                jsonPath("$[0].id") { value(900_102) }
                jsonPath("$[0].status") { value("PAID") }
                jsonPath("$[0].productName") { value("키보드") }
                jsonPath("$[0].itemCount") { value(2) }
                jsonPath("$[0].totalAmount") { value(120_000) }
                jsonPath("$[0].items") { doesNotExist() } // 항목·배송지는 상세 조회에서
                jsonPath("$[1].id") { value(900_101) }
            }
        }

        it("다른 회원의 주문은 404") {
            val others = createOrder(memberId = 2)
            mockMvc.get("/api/v1/orders/$others") { header("X-Member-Id", 1) }
                .andExpect { status { isNotFound() } }
        }
    }

    describe("주문 취소 (POST /api/v1/orders/{id}/cancel)") {
        it("결제 대기 주문은 취소된다 (204)") {
            val id = createOrder(memberId = 1)
            mockMvc.post("/api/v1/orders/$id/cancel") { header("X-Member-Id", 1) }
                .andExpect { status { isNoContent() } }
            getStatus(memberId = 1, orderId = id) shouldBe "CANCELLED"
        }

        it("다른 회원의 주문은 취소할 수 없다 (404)") {
            val others = createOrder(memberId = 2)
            mockMvc.post("/api/v1/orders/$others/cancel") { header("X-Member-Id", 1) }
                .andExpect { status { isNotFound() } }
            getStatus(memberId = 2, orderId = others) shouldBe "CREATED"
        }

        it("배송 중인 주문은 409") {
            val id = createOrder(memberId = 1)
            changeStatus(id, "PAID")
            changeStatus(id, "SHIPPING")

            mockMvc.post("/api/v1/orders/$id/cancel") { header("X-Member-Id", 1) }
                .andExpect { status { isConflict() } }
        }
    }

    describe("배송지 변경 (PATCH /api/v1/orders/{id}/shipping-info)") {
        fun updateShippingInfo(memberId: Long, orderId: Long, address: String = "부산시 해운대구") =
            mockMvc.patch("/api/v1/orders/$orderId/shipping-info") {
                header("X-Member-Id", memberId)
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(
                    UpdateShippingInfoRequest(receiverName = "김철수", receiverPhone = "010-9999-8888", address = address),
                )
            }

        it("결제 대기 주문은 배송지를 바꿀 수 있다 (204)") {
            val id = createOrder(memberId = 1)
            updateShippingInfo(memberId = 1, orderId = id).andExpect { status { isNoContent() } }

            mockMvc.get("/api/v1/orders/$id") { header("X-Member-Id", 1) }.andExpect {
                jsonPath("$.receiverName") { value("김철수") }
                jsonPath("$.receiverPhone") { value("010-9999-8888") }
                jsonPath("$.address") { value("부산시 해운대구") }
            }
        }

        it("결제가 완료된 주문은 409 (배송이 이미 이전 주소로 만들어졌을 수 있음)") {
            val id = createOrder(memberId = 1)
            changeStatus(id, "PAID")
            updateShippingInfo(memberId = 1, orderId = id).andExpect { status { isConflict() } }
        }

        it("빈 주소는 400, 다른 회원의 주문은 404") {
            val id = createOrder(memberId = 1)
            updateShippingInfo(memberId = 1, orderId = id, address = " ").andExpect { status { isBadRequest() } }
            updateShippingInfo(memberId = 2, orderId = id).andExpect { status { isNotFound() } }
        }
    }

    describe("관리자 (/api/v1/admin/orders)") {
        it("상태 전이: CREATED → PAID 는 204, PAID → DELIVERED(건너뛰기)는 409") {
            val id = createOrder(memberId = 1)
            changeStatus(id, "PAID").andExpect { status { isNoContent() } }
            getStatus(memberId = 1, orderId = id) shouldBe "PAID"
            changeStatus(id, "DELIVERED").andExpect { status { isConflict() } }
        }

        it("전체 목록을 상태로 거를 수 있다") {
            val paid = createOrder(memberId = 1)
            createOrder(memberId = 2)
            changeStatus(paid, "PAID")

            mockMvc.get("/api/v1/admin/orders").andExpect { jsonPath("$.length()") { value(2) } }
            mockMvc.get("/api/v1/admin/orders?status=PAID").andExpect {
                jsonPath("$.length()") { value(1) }
                jsonPath("$[0].id") { value(paid) }
            }
        }
    }
})
