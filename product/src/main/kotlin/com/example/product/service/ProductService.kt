package com.example.product.service

import com.example.product.api.ChangeStatusRequest
import com.example.product.api.ChangeStockRequest
import com.example.product.api.PageResponse
import com.example.product.api.ProductRequest
import com.example.product.api.ProductResponse
import com.example.product.api.toEntity
import com.example.product.api.toPageResponse
import com.example.product.api.toResponse
import com.example.product.domain.Product
import com.example.product.domain.ProductRepository
import com.example.product.domain.ProductStatus
import jakarta.persistence.EntityNotFoundException
import org.springframework.data.domain.Pageable
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class ProductService(
    private val productRepository: ProductRepository,
) {
    /** 고객용 목록: 판매 중인 상품만, 상품명 검색 */
    fun getOnSaleProducts(keyword: String?, pageable: Pageable): PageResponse<ProductResponse> {
        val page = if (keyword.isNullOrBlank()) {
            productRepository.findByStatus(ProductStatus.ON_SALE, pageable)
        } else {
            productRepository.findByStatusAndNameContainingIgnoreCase(ProductStatus.ON_SALE, keyword.trim(), pageable)
        }
        return page.toPageResponse { it.toResponse() }
    }

    /** 관리자용 목록: 모든 상태 */
    fun getAllProducts(pageable: Pageable): PageResponse<ProductResponse> =
        productRepository.findAll(pageable).toPageResponse { it.toResponse() }

    fun getProduct(productId: Long): ProductResponse = findProduct(productId).toResponse()

    @Transactional
    fun createProduct(request: ProductRequest): ProductResponse =
        productRepository.save(request.toEntity()).toResponse()

    @Transactional
    fun updateProduct(productId: Long, request: ProductRequest): ProductResponse =
        findProduct(productId).apply { update(request.name, request.description, request.price) }.toResponse()

    @Transactional
    fun changeStock(productId: Long, request: ChangeStockRequest): ProductResponse =
        findProduct(productId).apply { changeStock(request.stockQuantity) }.toResponse()

    @Transactional
    fun changeStatus(productId: Long, request: ChangeStatusRequest): ProductResponse =
        findProduct(productId).apply { changeStatus(request.status) }.toResponse()

    private fun findProduct(productId: Long): Product =
        productRepository.findByIdOrNull(productId)
            ?: throw EntityNotFoundException("해당 ID의 상품을 찾을 수 없습니다: $productId")
}
