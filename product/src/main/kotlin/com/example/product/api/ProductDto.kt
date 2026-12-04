package com.example.product.api

import com.example.product.domain.Product
import com.example.product.domain.ProductStatus
import org.springframework.data.domain.Page
import java.time.LocalDateTime

// 상품 등록·수정 요청 (관리자)
data class ProductRequest(
    val name: String,
    val description: String = "",
    val price: Long, // 원
    val stockQuantity: Int = 0, // 등록 시에만 사용 (수정 시 무시, 재고는 별도 API)
)

data class ChangeStockRequest(val stockQuantity: Int)

data class ChangeStatusRequest(val status: ProductStatus)

data class ProductResponse(
    val id: Long,
    val name: String,
    val description: String,
    val price: Long,
    val stockQuantity: Int,
    val soldOut: Boolean,
    val status: ProductStatus,
    val createdAt: LocalDateTime?,
)

/** 페이지 응답 (Spring 의 Page 를 그대로 직렬화하지 않고 필요한 값만) */
data class PageResponse<T>(
    val content: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
)

fun ProductRequest.toEntity() = Product(name, description, price, stockQuantity)

fun Product.toResponse() = ProductResponse(
    id = id!!,
    name = name,
    description = description,
    price = price,
    stockQuantity = stockQuantity,
    soldOut = soldOut,
    status = status,
    createdAt = createdAt,
)

fun <T : Any, R> Page<T>.toPageResponse(mapper: (T) -> R) = PageResponse(
    content = content.map(mapper),
    page = number,
    size = size,
    totalElements = totalElements,
    totalPages = totalPages,
)
