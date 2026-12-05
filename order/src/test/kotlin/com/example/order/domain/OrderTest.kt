package com.example.order.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

/** 주문 도메인 규칙 단위 테스트 (스프링 없이) */
class OrderTest : DescribeSpec({

    fun order(vararg lines: OrderLine = arrayOf(OrderLine(1, "키보드", 50_000, 2))) =
        Order.create(1L, lines.toList(), "홍길동", "010-1234-5678", "서울시")

    describe("주문 생성") {
        it("총액은 Σ(단가 × 수량), 상태는 CREATED") {
            val o = order(OrderLine(1, "키보드", 50_000, 2), OrderLine(2, "마우스", 20_000, 1))
            o.totalAmount shouldBe 120_000
            o.status shouldBe OrderStatus.CREATED
            o.items.size shouldBe 2
        }
        it("주문 항목이 비어 있으면 IllegalArgumentException") {
            shouldThrow<IllegalArgumentException> { Order.create(1L, emptyList(), "홍길동", "010", "서울") }
        }
        it("수량이 0 이하면 IllegalArgumentException") {
            shouldThrow<IllegalArgumentException> { order(OrderLine(1, "키보드", 1000, 0)) }
        }
        it("같은 상품이 중복되면 IllegalArgumentException") {
            shouldThrow<IllegalArgumentException> { order(OrderLine(1, "키보드", 1000, 1), OrderLine(1, "키보드", 1000, 2)) }
        }
        it("배송지가 비어 있으면 IllegalArgumentException") {
            shouldThrow<IllegalArgumentException> { Order.create(1L, listOf(OrderLine(1, "키보드", 1000, 1)), "", "010", "서울") }
        }
    }

    describe("상태 전이") {
        it("정상 흐름: CREATED → PAID → SHIPPING → DELIVERED") {
            val o = order()
            listOf(OrderStatus.PAID, OrderStatus.SHIPPING, OrderStatus.DELIVERED).forEach { o.changeStatus(it) }
            o.status shouldBe OrderStatus.DELIVERED
        }

        it("결제 대기(CREATED)에서 취소할 수 있다") {
            order().apply { cancel() }.status shouldBe OrderStatus.CANCELLED
        }

        it("취소 사유를 남길 수 있다 (SAGA 보상, 고객 취소는 사유 없음)") {
            order().apply { cancel("재고가 부족합니다") }.cancelReason shouldBe "재고가 부족합니다"
            order().apply { cancel() }.cancelReason shouldBe null
        }

        it("결제 완료(PAID)에서도 취소할 수 있다 (환불은 결제 서비스에서)") {
            order().apply {
                changeStatus(OrderStatus.PAID)
                cancel()
            }.status shouldBe OrderStatus.CANCELLED
        }

        it("배송 중(SHIPPING)이면 취소할 수 없다 → IllegalStateException") {
            val o = order().apply {
                changeStatus(OrderStatus.PAID)
                changeStatus(OrderStatus.SHIPPING)
            }
            shouldThrow<IllegalStateException> { o.cancel() }
        }

        it("단계를 건너뛸 수 없다 (CREATED → SHIPPING)") {
            shouldThrow<IllegalStateException> { order().changeStatus(OrderStatus.SHIPPING) }
        }

        it("취소된 주문은 더 이상 바꿀 수 없다") {
            val o = order().apply { cancel() }
            shouldThrow<IllegalStateException> { o.changeStatus(OrderStatus.PAID) }
        }
    }

    describe("배송지 변경 (09.02)") {
        it("결제 대기(CREATED)에서는 받는 사람·연락처·주소를 바꾼다") {
            val o = order().apply { updateShippingInfo("김철수", "010-9999-8888", "부산시") }
            o.receiverName shouldBe "김철수"
            o.receiverPhone shouldBe "010-9999-8888"
            o.address shouldBe "부산시"
        }

        it("결제 완료(PAID) 이후에는 바꿀 수 없다 → IllegalStateException") {
            val o = order().apply { changeStatus(OrderStatus.PAID) }
            shouldThrow<IllegalStateException> { o.updateShippingInfo("김철수", "010", "부산시") }
            o.address shouldBe "서울시"
        }

        it("취소된 주문도 바꿀 수 없다") {
            val o = order().apply { cancel() }
            shouldThrow<IllegalStateException> { o.updateShippingInfo("김철수", "010", "부산시") }
        }

        it("빈 값으로는 바꿀 수 없다 → IllegalArgumentException") {
            shouldThrow<IllegalArgumentException> { order().updateShippingInfo("김철수", "010", " ") }
        }
    }
})
