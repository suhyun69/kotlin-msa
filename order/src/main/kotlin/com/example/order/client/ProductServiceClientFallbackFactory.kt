package com.example.order.client

import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FallbackFactory
import org.springframework.stereotype.Component

/**
 * ProductServiceClient 호출이 실패했을 때 대신 쓸 구현체를 만든다. (06.05 폴백)
 *
 * 책의 fallback(고정 클래스) 대신 fallbackFactory 를 쓴다: 실패 원인(cause)을 알아야
 * "없는 상품(404)" 같은 정상적인 실패까지 '장애'로 덮어쓰지 않을 수 있기 때문.
 * - 404: 상품이 없다는 정상 응답 → 대체 응답 없이 400 으로 (서킷 실패로도 세지 않음: ignore-exceptions)
 * - 그 외(서킷 OPEN, 타임아웃, 연결 실패, 5xx): 장애 → "조회 불가" 기본 응답
 */
@Component // Feign 이 스프링 빈에서 찾으므로 반드시 빈으로 등록
class ProductServiceClientFallbackFactory : FallbackFactory<ProductServiceClient> {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun create(cause: Throwable): ProductServiceClient = object : ProductServiceClient {
        override fun getProduct(productId: Long): ProductResponse {
            if (cause is FeignException.NotFound) {
                throw IllegalArgumentException("존재하지 않는 상품입니다: $productId")
            }
            log.warn("Fallback for getProduct(productId={}) triggered: {}", productId, cause.toString())
            // 더 발전된 방식: 캐시(13장 Redis)의 오래된 상품 정보라도 돌려주기
            return ProductResponse.unavailable(productId)
        }
    }
}
