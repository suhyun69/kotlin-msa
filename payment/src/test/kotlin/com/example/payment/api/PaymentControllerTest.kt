package com.example.payment.api

import com.example.payment.TestcontainersConfiguration
import com.example.payment.domain.PaymentMethod
import com.example.payment.domain.PaymentRepository
import io.kotest.core.spec.style.DescribeSpec
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper

/** 통합 테스트: X-Member-Id 헤더(게이트웨이가 넣어 주는 값)로 회원을 구분한다. */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class PaymentControllerTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val paymentRepository: PaymentRepository,
) : DescribeSpec({

    beforeEach { paymentRepository.deleteAll() }

    fun pay(memberId: Long, orderId: Long, amount: Long = 120_000) =
        mockMvc.post("/api/v1/payments") {
            header("X-Member-Id", memberId)
            contentType = MediaType.APPLICATION_JSON
            content = jsonMapper.writeValueAsString(PaymentRequest(orderId, amount, PaymentMethod.CARD))
        }

    fun payAndGetId(memberId: Long, orderId: Long): Long {
        val body = pay(memberId, orderId).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return jsonMapper.readTree(body)["id"].asLong()
    }

    describe("결제 요청 (POST /api/v1/payments)") {
        it("모의 PG 가 즉시 승인한다") {
            pay(memberId = 7, orderId = 1).andExpect {
                status { isCreated() }
                jsonPath("$.memberId") { value(7) }
                jsonPath("$.orderId") { value(1) }
                jsonPath("$.status") { value("APPROVED") }
                jsonPath("$.paymentKey") { exists() }
            }
        }

        it("같은 주문을 두 번 결제하면 409") {
            payAndGetId(memberId = 7, orderId = 1)
            pay(memberId = 7, orderId = 1).andExpect { status { isConflict() } }
        }

        it("한도 초과는 402 로 거절되고 FAILED 이력이 남는다") {
            pay(memberId = 7, orderId = 1, amount = 20_000_000).andExpect {
                status { isPaymentRequired() }
                jsonPath("$.status") { value("FAILED") }
                jsonPath("$.failureReason") { exists() }
            }
            // 실패 후 재결제는 가능
            pay(memberId = 7, orderId = 1).andExpect { status { isCreated() } }
        }

        it("금액이 0 이하면 400") {
            pay(memberId = 7, orderId = 1, amount = 0).andExpect { status { isBadRequest() } }
        }

        it("X-Member-Id 헤더가 없으면 401") {
            mockMvc.post("/api/v1/payments") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"orderId":1,"amount":1000,"method":"CARD"}"""
            }.andExpect { status { isUnauthorized() } }
        }
    }

    describe("내 결제 조회") {
        it("주문 ID 로 거를 수 있고, 다른 회원의 결제는 보이지 않는다") {
            payAndGetId(memberId = 1, orderId = 10)
            payAndGetId(memberId = 1, orderId = 11)
            val others = payAndGetId(memberId = 2, orderId = 12)

            mockMvc.get("/api/v1/payments") { header("X-Member-Id", 1) }
                .andExpect { jsonPath("$.length()") { value(2) } }
            mockMvc.get("/api/v1/payments?orderId=11") { header("X-Member-Id", 1) }.andExpect {
                jsonPath("$.length()") { value(1) }
                jsonPath("$[0].orderId") { value(11) }
            }
            mockMvc.get("/api/v1/payments/$others") { header("X-Member-Id", 1) }
                .andExpect { status { isNotFound() } }
        }
    }

    describe("결제 취소 (POST /api/v1/payments/{id}/cancel)") {
        it("승인된 결제는 취소되고, 두 번째 취소는 409") {
            val id = payAndGetId(memberId = 1, orderId = 1)
            mockMvc.post("/api/v1/payments/$id/cancel") { header("X-Member-Id", 1) }
                .andExpect { jsonPath("$.status") { value("CANCELLED") } }
            mockMvc.post("/api/v1/payments/$id/cancel") { header("X-Member-Id", 1) }
                .andExpect { status { isConflict() } }
        }

        it("취소 후에는 같은 주문을 다시 결제할 수 있다") {
            val id = payAndGetId(memberId = 1, orderId = 1)
            mockMvc.post("/api/v1/payments/$id/cancel") { header("X-Member-Id", 1) }
            pay(memberId = 1, orderId = 1).andExpect { status { isCreated() } }
        }
    }

    describe("관리자 (GET /api/v1/admin/payments)") {
        it("전체 목록을 상태로 거를 수 있다") {
            payAndGetId(memberId = 1, orderId = 1)
            pay(memberId = 2, orderId = 2, amount = 20_000_000)

            mockMvc.get("/api/v1/admin/payments").andExpect { jsonPath("$.length()") { value(2) } }
            mockMvc.get("/api/v1/admin/payments?status=FAILED").andExpect {
                jsonPath("$.length()") { value(1) }
                jsonPath("$[0].orderId") { value(2) }
            }
        }
    }
})
