package com.example.order.client

import feign.Capability
import feign.Client
import feign.Request
import feign.Response
import io.github.resilience4j.retry.RetryRegistry
import org.springframework.stereotype.Component

/**
 * Feign 호출에 Resilience4j Retry 를 적용한다. (06.05 재시도)
 *
 * Spring Cloud Circuit Breaker 는 CircuitBreaker·TimeLimiter 만 감싸고 Retry 는 적용하지 않는다.
 * 또 폴백이 있으면 예외가 바깥으로 나오지 않으므로, 재시도는 서킷 '안쪽' 실제 HTTP 호출(Client)에서 한다.
 *   [서킷 브레이커 → (재시도 → HTTP 호출)] → 실패 시 폴백
 * → 재시도까지 모두 실패해야 서킷의 실패 1건으로 기록된다. (일시적 오류는 서킷에 영향 없음)
 *
 * Retry 설정은 Feign 클라이언트 이름으로 찾는다: resilience4j.retry.instances.product-service
 */
@Component
class RetryCapability(private val retryRegistry: RetryRegistry) : Capability {
    override fun enrich(client: Client): Client = RetryingClient(client, retryRegistry)
}

class RetryingClient(
    private val delegate: Client,
    private val retryRegistry: RetryRegistry,
) : Client {

    override fun execute(request: Request, options: Request.Options): Response {
        // 멱등한 GET 만 재시도 (POST 재시도 = 재고 차감·결제 중복 위험)
        if (request.httpMethod() != Request.HttpMethod.GET) return delegate.execute(request, options)

        val retry = retryRegistry.retry(request.requestTemplate().feignTarget().name())
        return try {
            retry.executeCallable {
                val response = delegate.execute(request, options) // IOException(연결 실패, 읽기 타임아웃)은 그대로 재시도 대상
                if (response.status() in RETRY_STATUSES) throw RetryableStatusException(response.buffered())
                response
            }
        } catch (e: RetryableStatusException) {
            e.response // 재시도를 다 써도 5xx 면, 마지막 응답을 그대로 돌려줘 Feign 이 평소처럼 처리(→ 서킷 실패 → 폴백)
        }
    }

    companion object {
        // 일시적인 장애 신호만 재시도. 500(서버 버그)은 다시 보내도 같으므로 제외 (게이트웨이 04.05 와 같은 기준)
        val RETRY_STATUSES = setOf(502, 503, 504)

        /** 응답 본문을 메모리에 읽어 두고 연결을 닫는다 (재시도 전 연결 반납) */
        private fun Response.buffered(): Response {
            val bytes = body()?.asInputStream()?.use { it.readAllBytes() }
            close()
            return toBuilder().body(bytes).build()
        }
    }
}

/** 재시도할 상태 코드(502/503/504) 응답 */
class RetryableStatusException(val response: Response) : RuntimeException("HTTP ${response.status()}")
