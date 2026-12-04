package com.example.gateway

import io.kotest.core.spec.style.DescribeSpec
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.cloud.context.environment.EnvironmentChangeEvent
import org.springframework.cloud.context.scope.refresh.RefreshScope
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.env.MapPropertySource
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient

/**
 * 동적 리프레시 테스트: 실행 중에 설정이 바뀌고 리프레시되면 재시작 없이 반영되는지 검증한다.
 *
 * /actuator/refresh 는 (1) Config Server 에서 설정을 다시 받아 Environment 를 갱신하고
 * (2) EnvironmentChangeEvent 로 @ConfigurationProperties 를 다시 바인딩하고 (3) @RefreshScope 빈을 다시 만든다.
 * 테스트에는 Config Server 가 없으므로 (1) 대신 Environment 에 직접 값을 넣고 (2), (3) 을 그대로 수행한다.
 * 이 스펙은 Environment 를 바꾸므로 다른 테스트와 컨텍스트를 공유하지 않도록 고유 속성을 준다.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["test.isolated-context=config-refresh"],
)
@AutoConfigureWebTestClient
class ConfigRefreshTest @Autowired constructor(
    private val webTestClient: WebTestClient,
    private val context: ConfigurableApplicationContext,
    private val refreshScope: RefreshScope,
) : DescribeSpec({

    fun enqueueOk() = memberServer.enqueue(MockResponse.Builder().code(200).body("{}").build())

    fun getMe(authorization: String?) = webTestClient.get().uri("/api/v1/members/me")
        .apply { if (authorization != null) header("Authorization", authorization) }
        .exchange()

    /** 설정 변경 + 리프레시 (/actuator/refresh 의 (2), (3) 단계) */
    fun changeConfigAndRefresh(name: String, properties: Map<String, Any>) {
        context.environment.propertySources.addFirst(MapPropertySource(name, properties))
        context.publishEvent(EnvironmentChangeEvent(context, properties.keys))
        refreshScope.refreshAll()
    }

    fun revert(name: String) {
        context.environment.propertySources.remove(name)
        context.publishEvent(EnvironmentChangeEvent(context, setOf("security.required-roles", "jwt.secret")))
        refreshScope.refreshAll()
    }

    afterEach {
        revert(OVERRIDE)
        memberServer.takeRequest(100, java.util.concurrent.TimeUnit.MILLISECONDS) // 남은 요청 비우기
    }

    describe("security.* (@ConfigurationProperties 재바인딩)") {
        it("역할 규칙을 추가하고 리프레시하면 재시작 없이 바로 403 으로 바뀐다") {
            enqueueOk()
            getMe(TestTokens.bearer(1L, "USER")).expectStatus().isOk

            changeConfigAndRefresh(
                OVERRIDE,
                mapOf(
                    "security.required-roles[0].path" to "/api/v1/members/me",
                    "security.required-roles[0].role" to "ADMIN",
                ),
            )

            getMe(TestTokens.bearer(1L, "USER")).expectStatus().isForbidden
            enqueueOk()
            getMe(TestTokens.bearer(1L, "USER", "ADMIN")).expectStatus().isOk
        }
    }

    describe("jwt.secret (@RefreshScope 빈 재생성)") {
        it("비밀 키를 바꾸고 리프레시하면 이전 키의 토큰은 401, 새 키의 토큰은 통과한다") {
            val newSecret = "rotated-secret-key-for-kotlin-msa-also-at-least-256-bits!!"
            changeConfigAndRefresh(OVERRIDE, mapOf("jwt.secret" to newSecret))

            getMe(TestTokens.bearer(1L)).expectStatus().isUnauthorized
            enqueueOk()
            getMe("Bearer ${TestTokens.token("1", secret = newSecret)}").expectStatus().isOk
        }
    }
}) {
    companion object {
        private const val OVERRIDE = "refresh-test-override"
        private val memberServer = MockWebServer().apply { start() }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.cloud.discovery.client.simple.instances.member-service[0].uri") {
                memberServer.url("/").toString().removeSuffix("/")
            }
        }
    }
}
