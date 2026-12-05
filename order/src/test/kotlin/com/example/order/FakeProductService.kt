package com.example.order

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 테스트용 가짜 product-service (MockWebServer).
 * GET /api/v1/products/{id} 에 등록된 상품을 JSON 으로, 없으면 404 를 돌려준다.
 * TestcontainersConfiguration 이 lb://product-service 가 이 서버를 가리키도록 등록한다.
 */
object FakeProductService {

    private val products = ConcurrentHashMap<Long, String>()

    /** true 면 모든 요청에 500 (장애 상황) */
    @Volatile
    var failing = false

    /** 실제로 도착한 요청 수 (서킷 OPEN 시 요청이 오지 않는지 확인용) */
    val hits = AtomicInteger()

    val server: MockWebServer = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                hits.incrementAndGet()
                if (failing) return MockResponse.Builder().code(500).build()
                val id = request.url.encodedPath.removePrefix("/api/v1/products/").toLongOrNull()
                val body = id?.let { products[it] } ?: return MockResponse.Builder().code(404).build()
                return MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "application/json")
                    .body(body)
                    .build()
            }
        }
        start()
    }

    val baseUrl: String get() = server.url("/").toString().removeSuffix("/")

    /** product-service 의 ProductResponse 와 같은 모양 (order 가 쓰지 않는 필드도 포함) */
    fun register(id: Long, name: String, price: Long, stockQuantity: Int, status: String = "ON_SALE") {
        products[id] = """
            {"id":$id,"name":"$name","description":"","price":$price,"stockQuantity":$stockQuantity,
             "soldOut":${stockQuantity == 0},"status":"$status","createdAt":"2026-01-01T00:00:00"}
        """.trimIndent()
    }

    fun clear() {
        products.clear()
        failing = false
        hits.set(0)
    }
}
