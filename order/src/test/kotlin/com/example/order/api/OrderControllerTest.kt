package com.example.order.api

import com.example.order.TestcontainersConfiguration
import com.example.order.domain.OrderRepository
import io.kotest.core.spec.style.DescribeSpec
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper

/** 통합 테스트: X-Member-Id 헤더(게이트웨이가 넣어 주는 값)로 회원을 구분한다. */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class OrderControllerTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val orderRepository: OrderRepository,
) : DescribeSpec({

    beforeEach { orderRepository.deleteAll() }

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
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return jsonMapper.readTree(body)["id"].asLong()
    }

    fun changeStatus(orderId: Long, status: String) =
        mockMvc.patch("/api/v1/admin/orders/$orderId/status") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"status":"$status"}"""
        }

    describe("주문 생성 (POST /api/v1/orders)") {
        it("총액을 계산해 결제 대기(CREATED) 상태로 생성한다") {
            mockMvc.post("/api/v1/orders") {
                header("X-Member-Id", 7)
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(request)
            }.andExpect {
                status { isCreated() }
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
            }.andExpect { status { isBadRequest() } }
        }

        it("X-Member-Id 헤더가 없으면(게이트웨이 우회) 401") {
            mockMvc.post("/api/v1/orders") {
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(request)
            }.andExpect { status { isUnauthorized() } }
        }
    }

    describe("내 주문 조회") {
        it("내 주문만 최신순으로 보인다") {
            val first = createOrder(memberId = 1)
            val second = createOrder(memberId = 1)
            createOrder(memberId = 2)

            mockMvc.get("/api/v1/orders") { header("X-Member-Id", 1) }.andExpect {
                jsonPath("$.length()") { value(2) }
                jsonPath("$[0].id") { value(second) }
                jsonPath("$[1].id") { value(first) }
            }
        }

        it("다른 회원의 주문은 404") {
            val others = createOrder(memberId = 2)
            mockMvc.get("/api/v1/orders/$others") { header("X-Member-Id", 1) }
                .andExpect { status { isNotFound() } }
        }
    }

    describe("주문 취소 (POST /api/v1/orders/{id}/cancel)") {
        it("결제 대기 주문은 취소된다") {
            val id = createOrder(memberId = 1)
            mockMvc.post("/api/v1/orders/$id/cancel") { header("X-Member-Id", 1) }
                .andExpect { jsonPath("$.status") { value("CANCELLED") } }
        }

        it("배송 중인 주문은 409") {
            val id = createOrder(memberId = 1)
            changeStatus(id, "PAID")
            changeStatus(id, "SHIPPING")

            mockMvc.post("/api/v1/orders/$id/cancel") { header("X-Member-Id", 1) }
                .andExpect { status { isConflict() } }
        }
    }

    describe("관리자 (/api/v1/admin/orders)") {
        it("상태 전이: CREATED → PAID 는 200, PAID → DELIVERED(건너뛰기)는 409") {
            val id = createOrder(memberId = 1)
            changeStatus(id, "PAID").andExpect { jsonPath("$.status") { value("PAID") } }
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
