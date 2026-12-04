package com.example.gateway

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import java.time.Duration

/**
 * 게이트웨이 안정성 테스트: 타임아웃(빠른 실패)과 재시도(일시적 장애 극복).
 * 테스트 시간을 줄이기 위해 글로벌 응답 타임아웃을 300ms 로 낮춘다.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.cloud.gateway.server.webflux.httpclient.response-timeout=300ms"],
)
@AutoConfigureWebTestClient
class GatewayResilienceTest @Autowired constructor(
    webTestClient: WebTestClient,
) : DescribeSpec({

    // 재시도 + 백오프 시간을 감안해 클라이언트 대기 시간을 넉넉히
    val client = webTestClient.mutate().responseTimeout(Duration.ofSeconds(10)).build()

    fun respond(code: Int) = memberServer.enqueue(MockResponse.Builder().code(code).body("{}").build())

    fun respondSlowly() = memberServer.enqueue(
        MockResponse.Builder().code(200).body("{}").headersDelay(2, java.util.concurrent.TimeUnit.SECONDS).build(),
    )

    /** 블록 실행 동안 member 로 전달된 요청 수 */
    fun forwardedCount(block: () -> Unit): Int {
        val before = memberServer.requestCount
        block()
        return memberServer.requestCount - before
    }

    fun getMember() = client.get().uri("/api/v1/members/1")
        .header("Authorization", TestTokens.bearer(1L))
        .exchange()

    fun join() = client.post().uri("/api/v1/members/join")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{}")
        .exchange()

    describe("재시도 (Retry 필터)") {
        it("GET 이 503 후 성공하면 재시도해서 200 을 돌려준다") {
            respond(503)
            respond(200)

            forwardedCount { getMember().expectStatus().isOk } shouldBe 2
        }

        it("GET 이 계속 503 이면 3번 재시도(총 4번) 후 503") {
            repeat(4) { respond(503) }

            forwardedCount { getMember().expectStatus().isEqualTo(503) } shouldBe 4
        }

        it("502, 504 도 재시도한다") {
            respond(502)
            respond(504)
            respond(200)

            forwardedCount { getMember().expectStatus().isOk } shouldBe 3
        }

        it("500 은 재시도하지 않는다 (재시도해도 결과가 같은 서버 오류)") {
            respond(500)

            forwardedCount { getMember().expectStatus().isEqualTo(500) } shouldBe 1
        }

        it("POST 는 멱등하지 않으므로 503 이어도 재시도하지 않는다") {
            respond(503)

            forwardedCount { join().expectStatus().isEqualTo(503) } shouldBe 1
        }
    }

    describe("타임아웃 (httpclient.response-timeout)") {
        it("응답이 타임아웃보다 늦으면 504 Gateway Timeout 으로 빠르게 실패한다") {
            respondSlowly()

            forwardedCount { join().expectStatus().isEqualTo(504) } shouldBe 1
        }

        it("GET 은 타임아웃도 일시적 장애로 보고 재시도한다") {
            respondSlowly()
            respond(200)

            forwardedCount { getMember().expectStatus().isOk } shouldBe 2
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
