package com.example.gateway

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.springframework.beans.factory.annotation.Autowired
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

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            // lb://member-service 가 MockWebServer 를 가리키도록 SimpleDiscoveryClient 에 인스턴스 등록
            registry.add("spring.cloud.discovery.client.simple.instances.member-service[0].uri") {
                memberServer.url("/").toString().removeSuffix("/")
            }
        }
    }
}
