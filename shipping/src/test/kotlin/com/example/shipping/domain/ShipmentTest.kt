package com.example.shipping.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class ShipmentTest : DescribeSpec({

    fun shipment() = Shipment(orderId = 1, memberId = 7, receiverName = "홍길동", receiverPhone = "010-1234-5678", address = "서울시 강남구")

    describe("생성") {
        it("출고 준비(READY) 상태로 시작한다") {
            shipment().status shouldBe ShipmentStatus.READY
        }

        it("받는 사람 정보가 비어 있으면 예외") {
            shouldThrow<IllegalArgumentException> {
                Shipment(orderId = 1, memberId = 7, receiverName = " ", receiverPhone = "010", address = "서울")
            }
        }
    }

    describe("상태 전이") {
        it("READY → SHIPPED → DELIVERED") {
            val s = shipment()
            s.ship("CJ대한통운", "123456789")
            s.status shouldBe ShipmentStatus.SHIPPED
            s.carrier shouldBe "CJ대한통운"
            s.trackingNumber shouldBe "123456789"
            s.shippedAt shouldNotBe null

            s.deliver()
            s.status shouldBe ShipmentStatus.DELIVERED
            s.deliveredAt shouldNotBe null
        }

        it("발송 전에는 배송 완료 처리할 수 없다") {
            shouldThrow<IllegalStateException> { shipment().deliver() }
        }

        it("이미 발송한 배송은 다시 발송할 수 없다") {
            val s = shipment().apply { ship("CJ대한통운", "1") }
            shouldThrow<IllegalStateException> { s.ship("한진", "2") }
        }

        it("운송장 번호가 비어 있으면 발송할 수 없다") {
            shouldThrow<IllegalArgumentException> { shipment().ship("CJ대한통운", "") }
        }

        it("READY 는 취소할 수 있고, 발송 후에는 취소할 수 없다") {
            shipment().apply { cancel() }.status shouldBe ShipmentStatus.CANCELLED

            val shipped = shipment().apply { ship("CJ대한통운", "1") }
            shouldThrow<IllegalStateException> { shipped.cancel() }
        }
    }
})
