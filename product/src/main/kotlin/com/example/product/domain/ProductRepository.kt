package com.example.product.domain

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository

interface ProductRepository : JpaRepository<Product, Long> {

    /** 판매 상태별 목록 */
    fun findByStatus(status: ProductStatus, pageable: Pageable): Page<Product>

    /** 판매 상태별 + 상품명 검색 (대소문자 무시) */
    fun findByStatusAndNameContainingIgnoreCase(status: ProductStatus, name: String, pageable: Pageable): Page<Product>
}
