package com.example.gateway.filter

import org.slf4j.LoggerFactory
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.cloud.gateway.filter.GlobalFilter
import org.springframework.core.Ordered
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

/**
 * 글로벌 필터: @Component 로 등록하면 모든 라우트에 자동 적용된다.
 * 모든 요청의 경로와 응답 상태 코드, 처리 시간을 로깅한다.
 */
@Component
class GlobalLoggingFilter : GlobalFilter, Ordered {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun filter(exchange: ServerWebExchange, chain: GatewayFilterChain): Mono<Void> {
        val request = exchange.request
        val startTime = System.currentTimeMillis()

        // --- Pre-Filter: 요청이 마이크로서비스로 가기 전 ---
        log.info(
            ">>>>> [Global Filter] Request: ID={}, Method={}, URI={}, Path={}",
            request.id, request.method, request.uri, request.path,
        )

        // --- Post-Filter: 마이크로서비스에서 응답이 돌아온 후 ---
        // chain.filter(exchange)가 실행되어야 다음 필터 또는 목적지로 요청이 전달된다.
        return chain.filter(exchange).then(
            Mono.fromRunnable {
                val latency = System.currentTimeMillis() - startTime
                // 구조화된 로그 (17.01): 상태 코드·지연 시간을 숫자 필드로 → "5xx 응답", "1초 넘게 걸린 요청" 같은 검색·집계
                log.atInfo()
                    .addKeyValue("requestId", request.id)
                    .addKeyValue("method", request.method.name())
                    .addKeyValue("path", request.path.value())
                    .addKeyValue("status", exchange.response.statusCode?.value())
                    .addKeyValue("latencyMs", latency)
                    .log("<<<<< [Global Filter] Response: ID={}, Status={}, latency={}ms", request.id, exchange.response.statusCode, latency)
            },
        )
    }

    // 낮은 값일수록 먼저 실행된다. 가장 먼저 실행해 전체 처리 시간을 측정한다.
    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE
}
