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
import com.example.product.config.CacheConfig.Companion.PRODUCTS
import com.example.product.domain.ProductStatus
import jakarta.persistence.EntityNotFoundException
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.data.domain.Pageable
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class ProductService(
    private val productRepository: ProductRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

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

    /**
     * 상품 상세 (13.02 캐시): 처음엔 DB 에서 읽어 Redis 'products::{id}' 에 저장, 이후에는 메서드를 실행하지 않고 캐시 값 반환.
     * order 가 주문마다 부르는 API 라 가장 많이 읽힌다. 없는 상품(예외)은 캐시하지 않는다.
     * (kotlin-spring 플러그인이 이 클래스·메서드를 open 으로 만들어 프록시가 가로챌 수 있다. 같은 클래스 안에서 부르면 프록시를 거치지 않아 캐시도 안 됨)
     */
    @Cacheable(PRODUCTS, key = "#productId")
    fun getProduct(productId: Long): ProductResponse {
        log.info("Cache miss → loading product {} from DB", productId)
        return findProduct(productId).toResponse()
    }

    @Transactional
    fun createProduct(request: ProductRequest): ProductResponse =
        productRepository.save(request.toEntity()).toResponse()

    @Transactional
    @CacheEvict(PRODUCTS, key = "#productId") // 바뀐 상품은 캐시에서 지운다 (커밋 후: transactionAware). 다음 조회가 DB 에서 다시 채움
    fun updateProduct(productId: Long, request: ProductRequest): ProductResponse =
        findProduct(productId).apply { update(request.name, request.description, request.price) }.toResponse()

    @Transactional
    @CacheEvict(PRODUCTS, key = "#productId") // 바뀐 상품은 캐시에서 지운다 (커밋 후: transactionAware). 다음 조회가 DB 에서 다시 채움
    fun changeStock(productId: Long, request: ChangeStockRequest): ProductResponse =
        findProduct(productId).apply { changeStock(request.stockQuantity) }.toResponse()

    @Transactional
    @CacheEvict(PRODUCTS, key = "#productId") // 바뀐 상품은 캐시에서 지운다 (커밋 후: transactionAware). 다음 조회가 DB 에서 다시 채움
    fun changeStatus(productId: Long, request: ChangeStatusRequest): ProductResponse =
        findProduct(productId).apply { changeStatus(request.status) }.toResponse()

    private fun findProduct(productId: Long): Product =
        productRepository.findByIdOrNull(productId)
            ?: throw EntityNotFoundException("해당 ID의 상품을 찾을 수 없습니다: $productId")
}
