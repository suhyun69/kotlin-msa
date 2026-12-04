package com.example.gateway.filter

import com.example.gateway.util.JwtUtil
import io.jsonwebtoken.JwtException
import org.slf4j.LoggerFactory
import org.springframework.cloud.gateway.filter.GatewayFilter
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.util.pattern.PathPatternParser
import reactor.core.publisher.Mono
import java.nio.charset.StandardCharsets

/**
 * JWT 인증 필터 (default-filters 로 모든 라우트에 적용).
 *
 * - 공개 경로(가입/로그인/API 문서)는 토큰 없이 통과
 * - 그 외에는 `Authorization: Bearer {JWT}` 를 검증하고, 성공 시 `X-Member-Id` 헤더를 추가해 전달
 * - 실패 시 내부 서비스로 보내지 않고 401 을 즉시 반환
 */
@Component
class AuthenticationFilter(
    private val jwtUtil: JwtUtil,
) : AbstractGatewayFilterFactory<AuthenticationFilter.Config>(Config::class.java) {

    // 설정 클래스 (현재는 사용하지 않음)
    class Config

    private val log = LoggerFactory.getLogger(javaClass)

    // 인증 없이 통과시킬 경로
    private val publicPaths = listOf(
        "/api/v1/members/join",
        "/api/v1/members/login",
        "/*/v3/api-docs", // 각 서비스 OpenAPI 문서 (Swagger UI)
    ).map { PathPatternParser.defaultInstance.parse(it) }

    override fun apply(config: Config): GatewayFilter = GatewayFilter { exchange, chain ->
        // 0. 클라이언트가 X-Member-Id 를 직접 넣어 위장하지 못하도록 항상 제거한다.
        val request = exchange.request.mutate()
            .headers { it.remove(MEMBER_ID_HEADER) }
            .build()

        // 1. 공개된 엔드포인트는 인증하지 않음
        if (publicPaths.any { it.matches(request.path.pathWithinApplication()) }) {
            return@GatewayFilter chain.filter(exchange.mutate().request(request).build())
        }

        // 2. 'Authorization' 헤더 존재 여부 확인
        val authorizationHeader = request.headers.getFirst(HttpHeaders.AUTHORIZATION)
            ?: return@GatewayFilter onError(exchange, "No Authorization header")

        // 3. 'Bearer ' 접두사로 시작하는 토큰 추출
        if (!authorizationHeader.startsWith(BEARER_PREFIX)) {
            return@GatewayFilter onError(exchange, "Invalid token format")
        }
        val token = authorizationHeader.removePrefix(BEARER_PREFIX)

        // 4. 토큰 검증 (서명, 형식, 만료)
        val memberId = try {
            jwtUtil.getMemberId(token)
        } catch (e: JwtException) {
            return@GatewayFilter onError(exchange, "Invalid token: ${e.message}")
        } catch (e: IllegalArgumentException) { // 빈 토큰, 숫자가 아닌 subject 등
            return@GatewayFilter onError(exchange, "Invalid token: ${e.message}")
        }

        // 5. 검증 성공 시, 요청에 'X-Member-Id' 헤더 추가 후 전달
        val authenticatedRequest = request.mutate()
            .header(MEMBER_ID_HEADER, memberId.toString())
            .build()
        chain.filter(exchange.mutate().request(authenticatedRequest).build())
    }

    private fun onError(exchange: ServerWebExchange, message: String): Mono<Void> {
        val request = exchange.request
        log.warn("[Auth] 401 {} {} - {}", request.method, request.path, message)

        val response = exchange.response
        response.statusCode = HttpStatus.UNAUTHORIZED
        response.headers.contentType = MediaType.APPLICATION_JSON
        val body = """{"status":401,"error":"Unauthorized","path":"${request.path}"}"""
        val buffer = response.bufferFactory().wrap(body.toByteArray(StandardCharsets.UTF_8))
        return response.writeWith(Mono.just(buffer))
    }

    companion object {
        const val MEMBER_ID_HEADER = "X-Member-Id"
        private const val BEARER_PREFIX = "Bearer "
    }
}
