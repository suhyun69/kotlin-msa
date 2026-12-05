package com.example.order.client

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable

/**
 * product-service 호출용 선언적 REST 클라이언트.
 * 인터페이스만 선언하면 Feign 이 런타임에 HTTP 호출 구현체를 만든다. (JpaRepository 와 같은 원리)
 *
 * name = Consul 에 등록된 서비스 이름 → LoadBalancer 가 인스턴스를 찾아 호출 (URL 하드코딩 없음)
 * 게이트웨이를 거치지 않고 서비스끼리 직접 호출한다. (내부 통신)
 *
 * fallbackFactory: 호출이 실패하면(서킷 OPEN, 타임아웃, 5xx 등) 예외 대신 대체 응답을 돌려준다. (06.05)
 */
@FeignClient(name = "product-service", fallbackFactory = ProductServiceClientFallbackFactory::class)
interface ProductServiceClient {

    // product-service 의 API 시그니처와 동일하게, Spring MVC 어노테이션 그대로 사용
    @GetMapping("/api/v1/products/{productId}")
    fun getProduct(@PathVariable productId: Long): ProductResponse
}
