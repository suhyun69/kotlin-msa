package com.example.gateway.filter

import com.example.gateway.config.SecurityProperties
import com.example.gateway.util.JwtUtil
import io.jsonwebtoken.JwtException
import org.slf4j.LoggerFactory
import org.springframework.cloud.gateway.filter.GatewayFilter
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.server.PathContainer
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.util.pattern.PathPatternParser
import reactor.core.publisher.Mono
import java.nio.charset.StandardCharsets

/**
 * JWT 인증 + 역할 기반 1차 인가 필터 (default-filters 로 모든 라우트에 적용).
 *
 * 1. 인증: 공개 경로(security.public-paths)가 아니면 `Authorization: Bearer {JWT}` 를 검증 → 실패 시 401
 * 2. 인가: 경로별 필요 역할(security.required-roles)이 있으면 토큰의 roles 클레임에 포함되는지 검사 → 없으면 403
 * 3. 성공 시 `X-Member-Id` 헤더를 추가해 내부 서비스로 전달
 *
 * 공개 경로·역할 규칙은 요청마다 SecurityProperties 에서 읽으므로, /actuator/refresh 로 바뀐 규칙이 바로 적용된다.
 */
@Component
class AuthenticationFilter(
    private val jwtUtil: JwtUtil,
    private val securityProperties: SecurityProperties,
) : AbstractGatewayFilterFactory<AuthenticationFilter.Config>(Config::class.java) {

    // 설정 클래스 (현재는 사용하지 않음)
    class Config

    private val log = LoggerFactory.getLogger(javaClass)

    private val parser = PathPatternParser.defaultInstance

    // 인증 없이 통과시킬 경로. 리프레시로 목록이 바뀌면 다시 파싱한다.
    private val publicPaths = Memo(securityProperties::publicPaths) { paths -> paths.map { parser.parse(it) } }

    // 경로 패턴별 필요 역할 (선언 순서대로 처음 일치하는 규칙 적용). 리프레시로 목록이 바뀌면 다시 파싱한다.
    private val requiredRoles = Memo(securityProperties::requiredRoles) { rules ->
        rules.map { parser.parse(it.path) to it.role }
    }

    override fun apply(config: Config): GatewayFilter = GatewayFilter { exchange, chain ->
        // 0. 클라이언트가 X-Member-Id 를 직접 넣어 위장하지 못하도록 항상 제거한다.
        val request = exchange.request.mutate()
            .headers { it.remove(MEMBER_ID_HEADER) }
            .build()
        val path = request.path.pathWithinApplication()

        // 1. 공개된 엔드포인트는 인증하지 않음
        if (publicPaths.get().any { it.matches(path) }) {
            return@GatewayFilter chain.filter(exchange.mutate().request(request).build())
        }

        // 2. 'Authorization' 헤더 존재 여부 확인
        val authorizationHeader = request.headers.getFirst(HttpHeaders.AUTHORIZATION)
            ?: return@GatewayFilter onError(exchange, HttpStatus.UNAUTHORIZED, "No Authorization header")

        // 3. 'Bearer ' 접두사로 시작하는 토큰 추출
        if (!authorizationHeader.startsWith(BEARER_PREFIX)) {
            return@GatewayFilter onError(exchange, HttpStatus.UNAUTHORIZED, "Invalid token format")
        }
        val token = authorizationHeader.removePrefix(BEARER_PREFIX)

        // 4. 인증 (Authentication): 서명, 형식, 만료 검증 (서명 검증은 한 번만)
        val (memberId, memberRoles) = try {
            val claims = jwtUtil.getAllClaims(token)
            jwtUtil.memberIdOf(claims) to jwtUtil.rolesOf(claims)
        } catch (e: JwtException) {
            return@GatewayFilter onError(exchange, HttpStatus.UNAUTHORIZED, "Invalid token: ${e.message}")
        } catch (e: IllegalArgumentException) { // 빈 토큰, 숫자가 아닌 subject 등
            return@GatewayFilter onError(exchange, HttpStatus.UNAUTHORIZED, "Invalid token: ${e.message}")
        }

        // 5. 인가 (Authorization): 경로에 필요한 역할이 토큰에 있는지 확인
        val requiredRole = getRequiredRoleForPath(path)
        if (requiredRole != null && requiredRole !in memberRoles) {
            return@GatewayFilter onError(
                exchange, HttpStatus.FORBIDDEN,
                "Required role missing: $requiredRole (member=$memberId, roles=$memberRoles)",
            )
        }

        // 6. 성공 시, 요청에 'X-Member-Id' 헤더 추가 후 전달
        val authenticatedRequest = request.mutate()
            .header(MEMBER_ID_HEADER, memberId.toString())
            .build()
        chain.filter(exchange.mutate().request(authenticatedRequest).build())
    }

    /** application.yml 설정을 기반으로 현재 경로에 필요한 역할을 찾아 반환 (없으면 null = 인증만 필요) */
    private fun getRequiredRoleForPath(path: PathContainer): String? =
        requiredRoles.get().firstOrNull { (pattern, _) -> pattern.matches(path) }?.second

    /**
     * 설정 값(source)이 바뀌었을 때만 다시 계산하는 캐시.
     * 리프레시 시 설정 객체에 새 List 가 바인딩되므로 참조가 바뀌었는지로 판단한다.
     */
    private class Memo<S : Any, T>(private val source: () -> S, private val compute: (S) -> T) {
        @Volatile
        private var cached: Pair<S, T>? = null

        fun get(): T {
            val current = source()
            cached?.let { (key, value) -> if (key === current) return value }
            return compute(current).also { cached = current to it }
        }
    }

    private fun onError(exchange: ServerWebExchange, status: HttpStatus, message: String): Mono<Void> {
        val request = exchange.request
        log.warn("[Auth] {} {} {} - {}", status.value(), request.method, request.path, message)

        val response = exchange.response
        response.statusCode = status
        response.headers.contentType = MediaType.APPLICATION_JSON
        val body = """{"status":${status.value()},"error":"${status.reasonPhrase}","path":"${request.path}"}"""
        val buffer = response.bufferFactory().wrap(body.toByteArray(StandardCharsets.UTF_8))
        return response.writeWith(Mono.just(buffer))
    }

    companion object {
        const val MEMBER_ID_HEADER = "X-Member-Id"
        private const val BEARER_PREFIX = "Bearer "
    }
}
