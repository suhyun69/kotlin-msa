package com.example.gateway.filter

import com.example.gateway.TestTokens
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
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
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * AuthenticationFilter 테스트: member 서비스 자리에 MockWebServer 를 두고
 * 토큰 상태별로 게이트웨이가 통과/차단(401)하는지, 전달되는 헤더가 올바른지 검증한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class AuthenticationFilterTest @Autowired constructor(
    private val webTestClient: WebTestClient,
) : DescribeSpec({

    fun enqueueOk() = memberServer.enqueue(MockResponse.Builder().code(200).body("{}").build())

    /** 차단된 요청은 member 로 전달되지 않아야 한다. */
    fun assertNotForwarded() = memberServer.takeRequest(200, TimeUnit.MILLISECONDS).shouldBeNull()

    fun getMember(authorization: String?) =
        webTestClient.get().uri("/api/v1/members/1")
            .apply { if (authorization != null) header("Authorization", authorization) }
            .exchange()

    describe("인증이 필요한 경로 (/api/v1/members/{id})") {
        it("유효한 토큰이면 통과하고 X-Member-Id 헤더를 추가해 전달한다") {
            enqueueOk()

            getMember(TestTokens.bearer(123L)).expectStatus().isOk

            val recorded = memberServer.takeRequest(5, TimeUnit.SECONDS)!!
            recorded.headers["X-Member-Id"] shouldBe "123"
        }

        it("Authorization 헤더가 없으면 401") {
            getMember(null)
                .expectStatus().isUnauthorized
                .expectBody().jsonPath("$.status").isEqualTo(401)
            assertNotForwarded()
        }

        it("Bearer 형식이 아니면 401") {
            getMember("Basic abc").expectStatus().isUnauthorized
            assertNotForwarded()
        }

        it("다른 비밀 키로 서명된(위변조) 토큰이면 401") {
            val forged = TestTokens.token("1", secret = "another-secret-key-that-is-also-at-least-256-bits-long!!")
            getMember("Bearer $forged").expectStatus().isUnauthorized
            assertNotForwarded()
        }

        it("만료된 토큰이면 401") {
            val expired = TestTokens.token("1", expiresAt = Date(System.currentTimeMillis() - 1_000))
            getMember("Bearer $expired").expectStatus().isUnauthorized
            assertNotForwarded()
        }

        it("형식이 깨진 토큰이면 401") {
            getMember("Bearer not.a.jwt").expectStatus().isUnauthorized
            assertNotForwarded()
        }

        it("클라이언트가 보낸 X-Member-Id 는 무시하고 토큰의 회원 ID 로 덮어쓴다") {
            enqueueOk()

            webTestClient.get().uri("/api/v1/members/1")
                .header("Authorization", TestTokens.bearer(123L))
                .header("X-Member-Id", "999")
                .exchange()
                .expectStatus().isOk

            val recorded = memberServer.takeRequest(5, TimeUnit.SECONDS)!!
            recorded.headers.values("X-Member-Id") shouldBe listOf("123")
        }
    }

    describe("역할 기반 인가 (security.required-roles)") {
        fun getAdminMembers(authorization: String) =
            webTestClient.get().uri("/api/v1/admin/members")
                .header("Authorization", authorization)
                .exchange()

        it("ADMIN 역할이 있으면 /api/v1/admin/** 를 통과한다") {
            enqueueOk()

            getAdminMembers(TestTokens.bearer(1L, "USER", "ADMIN")).expectStatus().isOk

            val recorded = memberServer.takeRequest(5, TimeUnit.SECONDS)!!
            recorded.url.encodedPath shouldBe "/api/v1/admin/members"
            recorded.headers["X-Member-Id"] shouldBe "1"
        }

        it("USER 역할만 있으면 /api/v1/admin/** 는 403") {
            getAdminMembers(TestTokens.bearer(2L, "USER"))
                .expectStatus().isForbidden
                .expectBody().jsonPath("$.status").isEqualTo(403)
            assertNotForwarded()
        }

        it("roles 클레임이 없는 토큰이면 /api/v1/admin/** 는 403") {
            getAdminMembers("Bearer ${TestTokens.token("3", roles = null)}").expectStatus().isForbidden
            assertNotForwarded()
        }

        it("토큰이 없으면 역할 검사 전에 401") {
            webTestClient.get().uri("/api/v1/admin/members").exchange().expectStatus().isUnauthorized
            assertNotForwarded()
        }

        it("역할 규칙이 없는 경로는 인증만 되면 통과한다 (roles 클레임 없어도)") {
            enqueueOk()
            getMember("Bearer ${TestTokens.token("4", roles = null)}").expectStatus().isOk
            memberServer.takeRequest(5, TimeUnit.SECONDS)!!
        }
    }

    describe("공개 경로") {
        it("회원 가입은 토큰 없이 통과한다") {
            enqueueOk()
            webTestClient.post().uri("/api/v1/members/join")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk
            memberServer.takeRequest(5, TimeUnit.SECONDS)!!
        }

        it("로그인은 토큰 없이 통과한다") {
            enqueueOk()
            webTestClient.post().uri("/api/v1/members/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk
            memberServer.takeRequest(5, TimeUnit.SECONDS)!!
        }

        it("API 문서는 토큰 없이 통과한다") {
            enqueueOk()
            webTestClient.get().uri("/member/v3/api-docs").exchange().expectStatus().isOk
            memberServer.takeRequest(5, TimeUnit.SECONDS)!!
        }

        it("공개 경로라도 클라이언트가 보낸 X-Member-Id 는 제거된다") {
            enqueueOk()
            webTestClient.post().uri("/api/v1/members/join")
                .header("X-Member-Id", "999")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk

            val recorded = memberServer.takeRequest(5, TimeUnit.SECONDS)!!
            recorded.headers["X-Member-Id"].shouldBeNull()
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
