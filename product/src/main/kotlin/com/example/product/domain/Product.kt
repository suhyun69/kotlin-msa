package com.example.product.domain

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * 상품 애그리거트.
 * 가격은 원(KRW) 단위 정수(Long)로 다룬다. 상태 변경은 모두 메서드를 통해서만 한다 (setter 는 protected).
 */
@Entity
@Table(name = "products")
class Product(
    name: String,
    description: String,
    price: Long,
    stockQuantity: Int,
) : BaseEntity() {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    var name: String = name
        protected set

    var description: String = description
        protected set

    var price: Long = price
        protected set

    var stockQuantity: Int = stockQuantity
        protected set

    @Enumerated(EnumType.STRING)
    var status: ProductStatus = ProductStatus.ON_SALE
        protected set

    init {
        validate(name, price)
        require(stockQuantity >= 0) { "재고는 0 이상이어야 합니다." }
    }

    /** 품절 여부 (판매 중이지만 재고가 없음) */
    val soldOut: Boolean get() = stockQuantity == 0

    fun update(name: String, description: String, price: Long) {
        validate(name, price)
        this.name = name
        this.description = description
        this.price = price
    }

    /** 재고를 지정한 수량으로 설정 (입고·재고 조정) */
    fun changeStock(quantity: Int) {
        require(quantity >= 0) { "재고는 0 이상이어야 합니다." }
        stockQuantity = quantity
    }

    /** 주문 시 재고 차감 (10.05 주문 SAGA 에서 사용) */
    fun decreaseStock(quantity: Int) {
        checkDecreasable(quantity)
        stockQuantity -= quantity
    }

    /** 차감할 수 있는지만 확인 (여러 상품을 모두 확인한 뒤 한꺼번에 차감하기 위해) */
    fun checkDecreasable(quantity: Int) {
        require(quantity > 0) { "차감 수량은 1 이상이어야 합니다." }
        check(status == ProductStatus.ON_SALE) { "판매 중인 상품이 아닙니다: $id" }
        check(stockQuantity >= quantity) { "재고가 부족합니다: 상품 $id, 재고 $stockQuantity, 요청 $quantity" }
    }

    /** 주문 취소 시 재고 복구 */
    fun increaseStock(quantity: Int) {
        require(quantity > 0) { "복구 수량은 1 이상이어야 합니다." }
        stockQuantity += quantity
    }

    fun changeStatus(status: ProductStatus) {
        this.status = status
    }

    private fun validate(name: String, price: Long) {
        require(name.isNotBlank()) { "상품명은 비어 있을 수 없습니다." }
        require(price >= 0) { "가격은 0 이상이어야 합니다." }
    }
}

enum class ProductStatus {
    ON_SALE, // 판매 중
    STOPPED, // 판매 중지 (목록에서 숨김, 주문 불가)
}
