package com.example.product.api

import com.example.product.TestcontainersConfiguration
import com.example.product.domain.ProductRepository
import io.kotest.core.spec.style.DescribeSpec
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import tools.jackson.databind.json.JsonMapper

/** 통합 테스트: MockMvc → 서비스 → PostgreSQL(Testcontainers) */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class ProductControllerTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val productRepository: ProductRepository,
) : DescribeSpec({

    beforeEach { productRepository.deleteAll() }

    fun create(name: String, price: Long = 10_000, stock: Int = 5): Long {
        val body = mockMvc.post("/api/v1/admin/products") {
            contentType = MediaType.APPLICATION_JSON
            content = jsonMapper.writeValueAsString(ProductRequest(name, "설명", price, stock))
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return jsonMapper.readTree(body)["id"].asLong()
    }

    describe("관리자 상품 관리 (/api/v1/admin/products)") {
        it("상품을 등록하면 201 과 판매 중 상태로 응답한다") {
            mockMvc.post("/api/v1/admin/products") {
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(ProductRequest("키보드", "기계식", 50_000, 10))
            }.andExpect {
                status { isCreated() }
                jsonPath("$.name") { value("키보드") }
                jsonPath("$.price") { value(50_000) }
                jsonPath("$.status") { value("ON_SALE") }
                jsonPath("$.soldOut") { value(false) }
            }
        }

        it("가격이 음수면 400") {
            mockMvc.post("/api/v1/admin/products") {
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(ProductRequest("키보드", "", -1, 0))
            }.andExpect { status { isBadRequest() } }
        }

        it("정보 수정, 재고 변경, 판매 중지") {
            val id = create("마우스")

            mockMvc.put("/api/v1/admin/products/$id") {
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(ProductRequest("무선 마우스", "저소음", 25_000))
            }.andExpect {
                jsonPath("$.name") { value("무선 마우스") }
                jsonPath("$.price") { value(25_000) }
                jsonPath("$.stockQuantity") { value(5) } // 수정 API 는 재고를 바꾸지 않는다
            }

            mockMvc.patch("/api/v1/admin/products/$id/stock") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"stockQuantity":0}"""
            }.andExpect { jsonPath("$.soldOut") { value(true) } }

            mockMvc.patch("/api/v1/admin/products/$id/status") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"status":"STOPPED"}"""
            }.andExpect { jsonPath("$.status") { value("STOPPED") } }
        }

        it("관리자 목록은 판매 중지 상품도 포함한다") {
            val stopped = create("단종 상품")
            create("판매 상품")
            mockMvc.patch("/api/v1/admin/products/$stopped/status") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"status":"STOPPED"}"""
            }

            mockMvc.get("/api/v1/admin/products").andExpect { jsonPath("$.totalElements") { value(2) } }
        }

        it("없는 상품 수정은 404") {
            mockMvc.put("/api/v1/admin/products/9999") {
                contentType = MediaType.APPLICATION_JSON
                content = jsonMapper.writeValueAsString(ProductRequest("x", "", 1))
            }.andExpect { status { isNotFound() } }
        }
    }

    describe("고객 상품 조회 (/api/v1/products)") {
        it("판매 중인 상품만 최신순으로, 페이지 정보와 함께 돌려준다") {
            create("A 키보드")
            val stopped = create("B 키보드")
            create("C 마우스")
            mockMvc.patch("/api/v1/admin/products/$stopped/status") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"status":"STOPPED"}"""
            }

            mockMvc.get("/api/v1/products?size=10").andExpect {
                status { isOk() }
                jsonPath("$.totalElements") { value(2) }
                jsonPath("$.content[0].name") { value("C 마우스") }
                jsonPath("$.content[1].name") { value("A 키보드") }
                jsonPath("$.page") { value(0) }
            }
        }

        it("상품명으로 검색한다 (대소문자 무시)") {
            create("Mechanical Keyboard")
            create("Mouse")

            mockMvc.get("/api/v1/products?keyword=keyboard").andExpect {
                jsonPath("$.totalElements") { value(1) }
                jsonPath("$.content[0].name") { value("Mechanical Keyboard") }
            }
        }

        it("상품 상세 조회, 없으면 404") {
            val id = create("모니터", price = 300_000)
            mockMvc.get("/api/v1/products/$id").andExpect { jsonPath("$.price") { value(300_000) } }
            mockMvc.get("/api/v1/products/9999").andExpect { status { isNotFound() } }
        }
    }

    it("OpenAPI 문서를 제공한다") {
        mockMvc.get("/v3/api-docs").andExpect {
            status { isOk() }
            jsonPath("$.info.title") { value("Product API") }
            jsonPath("$.paths['/api/v1/products']") { exists() }
            jsonPath("$.paths['/api/v1/admin/products']") { exists() }
        }
    }
})
