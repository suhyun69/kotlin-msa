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
                .exchange()
                .expectStatus().isOk
                .expectBody()
                .jsonPath("$.email").isEqualTo("gateway@email.com")

            val recorded = memberServer.takeRequest(5, TimeUnit.SECONDS)!!
            recorded.url.encodedPath shouldBe "/api/v1/members/1"
            recorded.method shouldBe "GET"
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
            registry.add("MEMBER_SERVICE_URI") { memberServer.url("/").toString().removeSuffix("/") }
        }
    }
}
