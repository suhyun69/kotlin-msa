package com.example.product.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

/** 상품 도메인 규칙 단위 테스트 (스프링 없이) */
class ProductTest : DescribeSpec({

    fun product(stock: Int = 10) = Product("키보드", "기계식", 50_000, stock)

    describe("생성·수정 검증") {
        it("상품명이 비어 있으면 IllegalArgumentException") {
            shouldThrow<IllegalArgumentException> { Product(" ", "", 1000, 0) }
        }
        it("가격이 음수면 IllegalArgumentException") {
            shouldThrow<IllegalArgumentException> { Product("키보드", "", -1, 0) }
        }
        it("재고가 음수면 IllegalArgumentException") {
            shouldThrow<IllegalArgumentException> { Product("키보드", "", 1000, -1) }
        }
        it("수정 시에도 같은 규칙을 적용한다") {
            shouldThrow<IllegalArgumentException> { product().update("키보드", "", -100) }
        }
    }

    describe("재고 차감 (decreaseStock)") {
        it("재고만큼 차감되고 0 이 되면 품절") {
            val p = product(stock = 3)
            p.decreaseStock(3)
            p.stockQuantity shouldBe 0
            p.soldOut shouldBe true
        }
        it("재고보다 많이 차감하면 IllegalStateException") {
            shouldThrow<IllegalStateException> { product(stock = 2).decreaseStock(3) }
        }
        it("판매 중지 상품은 차감할 수 없다") {
            val p = product().apply { changeStatus(ProductStatus.STOPPED) }
            shouldThrow<IllegalStateException> { p.decreaseStock(1) }
        }
        it("차감 수량이 0 이하면 IllegalArgumentException") {
            shouldThrow<IllegalArgumentException> { product().decreaseStock(0) }
        }
    }

    describe("재고 복구·변경") {
        it("increaseStock 은 재고를 늘린다") {
            product(stock = 1).apply { increaseStock(4) }.stockQuantity shouldBe 5
        }
        it("changeStock 은 음수를 허용하지 않는다") {
            shouldThrow<IllegalArgumentException> { product().changeStock(-1) }
        }
    }
})
