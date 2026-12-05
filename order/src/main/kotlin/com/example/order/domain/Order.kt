package com.example.order.domain

import jakarta.persistence.CascadeType
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.OneToMany
import jakarta.persistence.Table

/**
 * 주문 애그리거트 루트. 주문 항목(OrderItem)은 주문을 통해서만 만들고 바꾼다.
 *
 * 상품 정보(이름·단가)는 주문 시점의 스냅숏으로 저장한다. (상품 가격이 바뀌어도 주문 금액은 그대로)
 * 지금은 클라이언트가 보낸 값을 그대로 저장하며, 06장에서 상품 서비스 조회로 검증한다.
 */
@Entity
@Table(name = "orders") // ORDER 는 SQL 예약어
class Order private constructor(
    memberId: Long,
    receiverName: String,
    receiverPhone: String,
    address: String,
) : BaseEntity() {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    val memberId: Long = memberId

    @Enumerated(EnumType.STRING)
    var status: OrderStatus = OrderStatus.CREATED
        protected set

    var totalAmount: Long = 0
        protected set

    // 배송지 (배송 서비스가 배송을 만들 때 사용). 결제 전까지 updateShippingInfo 로만 바꿀 수 있다
    var receiverName: String = receiverName
        protected set
    var receiverPhone: String = receiverPhone
        protected set
    var address: String = address
        protected set

    @OneToMany(mappedBy = "order", cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.LAZY)
    protected val _items: MutableList<OrderItem> = mutableListOf()

    val items: List<OrderItem> get() = _items.toList()

    /** 다음 상태로 전이. 허용되지 않은 전이면 IllegalStateException (→ 409) */
    fun changeStatus(next: OrderStatus) {
        check(status.canChangeTo(next)) { "주문 상태를 $status 에서 $next 로 바꿀 수 없습니다: 주문 $id" }
        status = next
    }

    /** 취소 사유 (SAGA 보상으로 취소된 경우. 고객 취소는 null) */
    var cancelReason: String? = null
        protected set

    /**
     * 취소: 결제 전(CREATED)·결제 완료(PAID)까지만 가능, 배송이 시작되면 불가
     * @param reason 취소 사유 (SAGA 보상 10.04). 고객 취소는 null
     */
    fun cancel(reason: String? = null) {
        changeStatus(OrderStatus.CANCELLED)
        cancelReason = reason
    }

    /**
     * 배송지 변경 (wikidocs 09.02). 규칙은 애그리거트가 스스로 지킨다.
     * [규칙] 결제 전(CREATED)에만 바꿀 수 있다. 결제 완료(PAID) 시점의 배송지가 이벤트에 실려
     * shipping 이 배송을 만들기 때문에(07.05), 그 뒤에 바꾸면 주문과 배송의 주소가 달라진다.
     */
    fun updateShippingInfo(receiverName: String, receiverPhone: String, address: String) {
        check(status == OrderStatus.CREATED) { "결제가 완료된 주문은 배송지를 변경할 수 없습니다: 주문 $id ($status)" }
        validateShippingInfo(receiverName, receiverPhone, address)
        this.receiverName = receiverName
        this.receiverPhone = receiverPhone
        this.address = address
    }

    private fun addItem(productId: Long, productName: String, unitPrice: Long, quantity: Int) {
        _items += OrderItem(this, productId, productName, unitPrice, quantity)
        totalAmount += unitPrice * quantity
    }

    companion object {
        private fun validateShippingInfo(receiverName: String, receiverPhone: String, address: String) =
            require(receiverName.isNotBlank() && receiverPhone.isNotBlank() && address.isNotBlank()) {
                "받는 사람, 연락처, 주소는 필수입니다."
            }

        fun create(
            memberId: Long,
            lines: List<OrderLine>,
            receiverName: String,
            receiverPhone: String,
            address: String,
        ): Order {
            require(lines.isNotEmpty()) { "주문 항목이 비어 있습니다." }
            require(lines.map { it.productId }.toSet().size == lines.size) { "같은 상품이 중복되었습니다. 수량으로 합쳐 주세요." }
            validateShippingInfo(receiverName, receiverPhone, address)
            return Order(memberId, receiverName, receiverPhone, address).apply {
                lines.forEach { addItem(it.productId, it.productName, it.unitPrice, it.quantity) }
            }
        }
    }
}

/** 주문 생성 입력 한 줄 (도메인용) */
data class OrderLine(
    val productId: Long,
    val productName: String,
    val unitPrice: Long,
    val quantity: Int,
)

/**
 * 주문 상태와 허용되는 전이.
 * CREATED(결제 대기) → PAID(결제 완료) → SHIPPING(배송 중) → DELIVERED(배송 완료)
 * CREATED, PAID → CANCELLED(취소)
 */
enum class OrderStatus {
    CREATED, PAID, SHIPPING, DELIVERED, CANCELLED;

    fun canChangeTo(next: OrderStatus): Boolean = next in transitions.getValue(this)

    private companion object {
        val transitions = mapOf(
            CREATED to setOf(PAID, CANCELLED),
            PAID to setOf(SHIPPING, CANCELLED),
            SHIPPING to setOf(DELIVERED),
            DELIVERED to emptySet(),
            CANCELLED to emptySet(),
        )
    }
}
