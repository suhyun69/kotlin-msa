package com.example.order.client

/**
 * product-service 의 상품 응답 중 order 가 쓰는 필드만 정의한 "API 계약" DTO.
 * (product 의 ProductResponse 와 필드 이름·타입이 같아야 한다. 나머지 필드는 무시)
 */
data class ProductResponse(
    val id: Long,
    val name: String,
    val price: Long,
    val stockQuantity: Int,
    val status: String, // ON_SALE, STOPPED (product 의 enum 에 의존하지 않도록 문자열)
) {
    val onSale: Boolean get() = status == "ON_SALE"
}
