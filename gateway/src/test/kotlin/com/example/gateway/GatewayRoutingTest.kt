package com.example.gateway

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldHaveLength
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.string.shouldStartWith
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import java.util.concurrent.TimeUnit

/**
 * 라우팅 테스트: member 서비스 자리에 MockWebServer 를 두고,
 * 게이트웨이가 경로 조건에 맞는 요청을 그대로 전달하는지 검증한다.
 * (인증이 필요한 경로는 유효한 JWT 를 함께 보낸다. 인증 동작 자체는 AuthenticationFilterTest 에서 검증)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@AutoConfigureTracing // 테스트에서는 기본으로 추적이 꺼져 있다 (17.04 추적 검증용으로 켬)
class GatewayRoutingTest @Autowired constructor(
    private val webTestClient: WebTestClient,
) : DescribeSpec({

    describe("member-service-route") {
        it("/api/v1/members/** 요청을 member 서비스로 전달한다") {
            memberServer.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "application/json")
                    .body("""{"id":1,"email":"gateway@email.com","name":"Gateway User"}""")
                    .build(),
            )

            webTestClient.get().uri("/api/v1/members/1")
                .header("Authorization", TestTokens.bearer(1L))
                .exchange()
                .expectStatus().isOk
                .expectBody()
                .jsonPath("$.email").isEqualTo("gateway@email.com")

            val recorded = memberServer.takeRequest(5, TimeUnit.SECONDS)!!
            recorded.url.encodedPath shouldBe "/api/v1/members/1"
            recorded.method shouldBe "GET"
        }

        it("AddRequestHeader/AddResponseHeader 필터가 헤더를 추가한다") {
            memberServer.enqueue(MockResponse.Builder().code(200).body("{}").build())

            webTestClient.get().uri("/api/v1/members/2")
                .header("Authorization", TestTokens.bearer(2L))
                .exchange()
                .expectStatus().isOk
                .expectHeader().valueEquals("X-Response-Source", "gateway-service")

            val recorded = memberServer.takeRequest(5, TimeUnit.SECONDS)!!
            recorded.headers["X-Request-Source"] shouldBe "gateway-service"
        }
    }

    describe("이커머스 서비스 라우트") {
        // 경로 → 서비스. 각 서비스 자리에 같은 MockWebServer(commerceServer)를 둔다.
        listOf(
            "/api/v1/admin/products/1" to "product",
            "/api/v1/orders/1" to "order",
            "/api/v1/payments/1" to "payment",
            "/api/v1/shipments/1" to "shipping",
        ).forEach { (path, service) ->
            it("$path 요청을 $service 서비스로 전달한다") {
                commerceServer.enqueue(MockResponse.Builder().code(200).body("{}").build())

                webTestClient.get().uri(path)
                    .header("Authorization", TestTokens.bearer(1L, "USER", "ADMIN"))
                    .exchange()
                    .expectStatus().isOk

                commerceServer.takeRequest(5, TimeUnit.SECONDS)!!.url.encodedPath shouldBe path
            }
        }

        it("상품 조회(/api/v1/products/**)는 토큰 없이도 통과한다") {
            commerceServer.enqueue(MockResponse.Builder().code(200).body("[]").build())

            webTestClient.get().uri("/api/v1/products?keyword=키보드")
                .exchange()
                .expectStatus().isOk

            commerceServer.takeRequest(5, TimeUnit.SECONDS)!!.url.encodedPath shouldBe "/api/v1/products"
        }
    }

    describe("분산 추적 (17.04)") {
        it("traceId 를 응답 헤더 X-Trace-Id 로 돌려주고, 같은 traceId 를 W3C traceparent 헤더로 다음 서비스에 넘긴다") {
            commerceServer.enqueue(MockResponse.Builder().code(200).body("[]").build())

            val traceId = webTestClient.get().uri("/api/v1/products")
                .exchange()
                .expectStatus().isOk
                .returnResult(String::class.java)
                .responseHeaders.getFirst("X-Trace-Id")!!

            traceId shouldHaveLength 32
            // traceparent = 00-{traceId}-{게이트웨이가 만든 하위 스팬 ID}-{플래그: 01 샘플링, 03 샘플링 + 무작위 traceId}
            commerceServer.takeRequest(5, TimeUnit.SECONDS)!!.headers["traceparent"]!! shouldMatch "00-$traceId-[0-9a-f]{16}-0[13]"
        }

        it("클라이언트가 traceparent 를 보내면 새로 만들지 않고 그 traceId 를 이어간다") {
            commerceServer.enqueue(MockResponse.Builder().code(200).body("[]").build())
            val clientTraceId = "4bf92f3577b34da6a3ce929d0e0e4736"

            webTestClient.get().uri("/api/v1/products")
                .header("traceparent", "00-$clientTraceId-00f067aa0ba902b7-01")
                .exchange()
                .expectStatus().isOk
                .expectHeader().valueEquals("X-Trace-Id", clientTraceId)

            commerceServer.takeRequest(5, TimeUnit.SECONDS)!!.headers["traceparent"]!! shouldStartWith "00-$clientTraceId-"
        }
    }

    describe("OpenAPI 문서") {
        it("/member/v3/api-docs 를 member 의 /v3/api-docs 로 전달한다") {
            memberServer.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "application/json")
                    .body("""{"openapi":"3.1.0","info":{"title":"Member API"}}""")
                    .build(),
            )

            webTestClient.get().uri("/member/v3/api-docs")
                .exchange()
                .expectStatus().isOk
                .expectBody()
                .jsonPath("$.info.title").isEqualTo("Member API")

            val recorded = memberServer.takeRequest(5, TimeUnit.SECONDS)!!
            recorded.url.encodedPath shouldBe "/v3/api-docs"
        }

        it("Swagger UI 설정에 member 문서가 등록되어 있다") {
            webTestClient.get().uri("/v3/api-docs/swagger-config")
                .exchange()
                .expectStatus().isOk
                .expectBody()
                .jsonPath("$.urls[0].name").isEqualTo("member")
                .jsonPath("$.urls[0].url").isEqualTo("/member/v3/api-docs")
        }
    }

    describe("라우트가 없는 경로") {
        it("404 를 반환한다") {
            webTestClient.get().uri("/api/v1/unknown")
                .exchange()
                .expectStatus().isNotFound
        }
    }
}) {
    companion object {
        private val memberServer = MockWebServer().apply { start() }
        private val commerceServer = MockWebServer().apply { start() }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            // lb://member-service 가 MockWebServer 를 가리키도록 SimpleDiscoveryClient 에 인스턴스 등록
            registry.add("spring.cloud.discovery.client.simple.instances.member-service[0].uri") {
                memberServer.url("/").toString().removeSuffix("/")
            }
            listOf("product", "order", "payment", "shipping").forEach { name ->
                registry.add("spring.cloud.discovery.client.simple.instances.$name-service[0].uri") {
                    commerceServer.url("/").toString().removeSuffix("/")
                }
            }
        }
    }
}
