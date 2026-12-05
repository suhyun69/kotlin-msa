package com.example.order.client

/** product-service 를 지금 호출할 수 없음 (서킷 OPEN, 타임아웃, 연결 실패, 5xx) → 503 */
class ProductServiceUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
