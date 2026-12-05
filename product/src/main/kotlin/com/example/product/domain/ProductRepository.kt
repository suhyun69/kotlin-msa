package com.example.product.domain

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface ProductRepository : JpaRepository<Product, Long> {

    /** 판매 상태별 목록 */
    fun findByStatus(status: ProductStatus, pageable: Pageable): Page<Product>

    /** 판매 상태별 + 상품명 검색 (대소문자 무시) */
    fun findByStatusAndNameContainingIgnoreCase(status: ProductStatus, name: String, pageable: Pageable): Page<Product>

    /**
     * 재고 차감용: 상품들을 쓰기 잠금(SELECT ... FOR UPDATE)으로 읽는다. (10.05)
     * 같은 상품을 동시에 차감하는 주문끼리는 차례로 처리된다. id 순서로 잠가 교착(deadlock)을 피한다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id in :ids order by p.id")
    fun findAllForUpdate(ids: Collection<Long>): List<Product>
}
