package com.example.shipping.api

import com.example.shipping.TestcontainersConfiguration
import com.example.shipping.domain.ShipmentRepository
import io.kotest.core.spec.style.DescribeSpec
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper

@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class ShipmentControllerTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val shipmentRepository: ShipmentRepository,
) : DescribeSpec({

    beforeEach { shipmentRepository.deleteAll() }

    fun create(orderId: Long, memberId: Long = 7) =
        mockMvc.post("/api/v1/admin/shipments") {
            contentType = MediaType.APPLICATION_JSON
            content = jsonMapper.writeValueAsString(
                CreateShipmentRequest(orderId, memberId, "홍길동", "010-1234-5678", "서울시 강남구"),
            )
        }

    fun createAndGetId(orderId: Long, memberId: Long = 7): Long {
        val body = create(orderId, memberId).andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return jsonMapper.readTree(body)["id"].asLong()
    }

    fun ship(id: Long) = mockMvc.post("/api/v1/admin/shipments/$id/ship") {
        contentType = MediaType.APPLICATION_JSON
        content = """{"carrier":"CJ대한통운","trackingNumber":"123456789"}"""
    }

    describe("관리자 배송 처리 (/api/v1/admin/shipments)") {
        it("생성하면 READY, 같은 주문으로 다시 생성하면 409") {
            create(orderId = 1).andExpect {
                status { isCreated() }
                jsonPath("$.status") { value("READY") }
            }
            create(orderId = 1).andExpect { status { isConflict() } }
        }

        it("발송 → 배송 완료") {
            val id = createAndGetId(orderId = 1)
            ship(id).andExpect {
                jsonPath("$.status") { value("SHIPPED") }
                jsonPath("$.trackingNumber") { value("123456789") }
            }
            mockMvc.post("/api/v1/admin/shipments/$id/deliver").andExpect {
                jsonPath("$.status") { value("DELIVERED") }
                jsonPath("$.deliveredAt") { exists() }
            }
        }

        it("발송 전 배송 완료는 409, 발송 후 취소도 409") {
            val id = createAndGetId(orderId = 1)
            mockMvc.post("/api/v1/admin/shipments/$id/deliver").andExpect { status { isConflict() } }
            ship(id)
            mockMvc.post("/api/v1/admin/shipments/$id/cancel").andExpect { status { isConflict() } }
        }

        it("없는 배송은 404") {
            mockMvc.post("/api/v1/admin/shipments/999999/deliver").andExpect { status { isNotFound() } }
        }

        it("전체 목록을 상태로 거를 수 있다") {
            val shipped = createAndGetId(orderId = 1)
            createAndGetId(orderId = 2)
            ship(shipped)

            mockMvc.get("/api/v1/admin/shipments").andExpect { jsonPath("$.length()") { value(2) } }
            mockMvc.get("/api/v1/admin/shipments?status=SHIPPED").andExpect {
                jsonPath("$.length()") { value(1) }
                jsonPath("$[0].id") { value(shipped) }
            }
        }
    }

    describe("고객 배송 조회 (/api/v1/shipments)") {
        it("주문 ID 로 내 배송을 찾고, 다른 회원의 배송은 404") {
            createAndGetId(orderId = 1, memberId = 1)
            val others = createAndGetId(orderId = 2, memberId = 2)

            mockMvc.get("/api/v1/shipments?orderId=1") { header("X-Member-Id", 1) }.andExpect {
                jsonPath("$.length()") { value(1) }
                jsonPath("$[0].orderId") { value(1) }
            }
            mockMvc.get("/api/v1/shipments?orderId=2") { header("X-Member-Id", 1) }
                .andExpect { jsonPath("$.length()") { value(0) } }
            mockMvc.get("/api/v1/shipments/$others") { header("X-Member-Id", 1) }
                .andExpect { status { isNotFound() } }
        }

        it("X-Member-Id 헤더가 없으면 401") {
            mockMvc.get("/api/v1/shipments").andExpect { status { isUnauthorized() } }
        }
    }
})
