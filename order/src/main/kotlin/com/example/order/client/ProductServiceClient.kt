package com.example.order.client

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.github.resilience4j.kotlin.circuitbreaker.executeSuspendFunction
import io.github.resilience4j.kotlin.retry.executeSuspendFunction
import io.github.resilience4j.kotlin.timelimiter.executeSuspendFunction
import io.github.resilience4j.retry.RetryRegistry
import io.github.resilience4j.timelimiter.TimeLimiterRegistry
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.springframework.web.reactive.function.client.awaitBody

/**
 * product-service 호출 클라이언트 (wikidocs 12.05: Feign 인터페이스 → WebClient 구체 클래스)
 *
 * awaitBody(): 응답이 올 때까지 스레드를 막지 않고 코루틴만 일시 중단한다. (Feign 은 호출 스레드를 붙잡음)
 *
 * 06.04~06.05 의 안정성 장치는 Resilience4j 코루틴 확장(resilience4j-kotlin)으로 그대로 건다:
 *   서킷 브레이커 → 타임 리미터(재시도 포함 전체 4초) → 재시도(502/503/504, 연결 실패·응답 타임아웃) → HTTP 호출
 * 재시도까지 모두 실패해야 서킷의 실패 1건이다. 설정 이름은 전과 같은 product-service (resilience4j.*.instances.product-service)
 *
 * 폴백: 장애(서킷 OPEN, 타임아웃, 연결 실패, 5xx)면 "조회 불가" 응답, 없는 상품(404)은 장애가 아니므로 400 으로.
 */
@Component
class ProductServiceClient(
    webClientBuilder: WebClient.Builder, // @LoadBalanced 빌더 (WebClientConfig)
    circuitBreakerRegistry: CircuitBreakerRegistry,
    retryRegistry: RetryRegistry,
    timeLimiterRegistry: TimeLimiterRegistry,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 서비스 이름을 호스트로 → LoadBalancer 가 실제 인스턴스 주소로 바꿈
    private val webClient = webClientBuilder.clone().baseUrl("http://$SERVICE").build()

    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(SERVICE)
    private val retry = retryRegistry.retry(SERVICE)
    private val timeLimiter = timeLimiterRegistry.timeLimiter(SERVICE)

    /** 상품 조회. 장애면 [ProductResponse.unavailable], 없는 상품이면 IllegalArgumentException */
    suspend fun getProduct(productId: Long): ProductResponse =
        try {
            circuitBreaker.executeSuspendFunction {
                timeLimiter.executeSuspendFunction {
                    retry.executeSuspendFunction { fetch(productId) }
                }
            }
        } catch (e: ProductNotFoundException) {
            throw IllegalArgumentException("존재하지 않는 상품입니다: $productId")
        } catch (e: CancellationException) {
            throw e // 요청 취소는 폴백으로 덮지 않는다 (타임 리미터의 시간 초과는 TimeoutCancellationException 이 아니라 아래로 옴)
        } catch (e: Exception) {
            log.warn("Fallback for getProduct(productId={}) triggered: {}", productId, e.toString())
            ProductResponse.unavailable(productId)
        }

    private suspend fun fetch(productId: Long): ProductResponse =
        try {
            webClient.get()
                .uri("/api/v1/products/{productId}", productId)
                .retrieve() // 4xx·5xx → WebClientResponseException
                .awaitBody<ProductResponse>() // 여기서 코루틴이 일시 중단, 응답이 오면 재개
        } catch (e: WebClientResponseException.NotFound) {
            throw ProductNotFoundException(productId) // 서킷 실패로 세지 않음 (ignore-exceptions), 재시도도 안 함
        }

    companion object {
        const val SERVICE = "product-service"
    }
}

/** product 에 없는 상품 (404): 정상적인 실패 */
class ProductNotFoundException(productId: Long) : RuntimeException("Product not found: $productId")
