package com.example.order.client

import org.springframework.cloud.openfeign.CircuitBreakerNameResolver
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Feign 서킷 브레이커 이름 규칙.
 *
 * Spring Cloud OpenFeign 의 기본 이름은 "메서드 단위"(예: ProductServiceClient#getProduct(Long))라서
 * 설정의 resilience4j.circuitbreaker.instances.product-service 와 이어지지 않는다.
 * → @FeignClient 의 name(서비스 이름)을 그대로 쓰게 해, 서비스 하나에 서킷 하나를 둔다.
 *   (product-service 의 어느 API 가 실패하든 같은 서킷의 실패율로 집계)
 */
@Configuration
class FeignCircuitBreakerConfig {

    @Bean
    fun circuitBreakerNameResolver() = CircuitBreakerNameResolver { feignClientName, _, _ -> feignClientName }
}
