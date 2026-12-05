package com.example.order.api

import com.example.order.service.OrderQueryService
import com.example.order.service.OrderService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.net.URI

/**
 * 고객 주문 API. 회원 ID 는 게이트웨이가 JWT 에서 꺼내 넣어 주는 X-Member-Id 헤더로 받는다.
 *
 * CQRS (wikidocs 09.02): 쓰기 요청은 명령(Command)으로 바꿔 OrderService 에 보내고, 조회는 OrderQueryService 로.
 * 쓰기 응답에는 주문 내용을 싣지 않는다. (생성은 Location + ID, 변경·취소는 204)
 */
@Tag(name = "Order", description = "주문 API (로그인 필요)")
@RestController
@RequestMapping("/api/v1/orders")
class OrderController(
    private val orderService: OrderService,
    private val orderQueryService: OrderQueryService,
) {
    // ---- Command ----

    @Operation(
        summary = "주문 생성",
        description = "결제 대기(CREATED) 상태로 생성. 총액 = Σ(단가 × 수량). 응답은 새 주문 ID 와 Location 헤더 (상세는 GET 으로 조회)",
    )
    @ApiResponse(responseCode = "201", description = "주문 생성")
    @ApiResponse(responseCode = "400", description = "빈 주문, 수량 0 이하, 중복 상품, 배송지 누락 등")
    @PostMapping
    fun createOrder(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @RequestBody request: CreateOrderRequest,
    ): ResponseEntity<CreateOrderResponse> {
        val orderId = orderService.createOrder(request.toCommand(memberId))
        return ResponseEntity.created(URI.create("/api/v1/orders/$orderId")).body(CreateOrderResponse(orderId))
    }

    @Operation(summary = "배송지 변경", description = "받는 사람·연락처·주소를 바꾼다. 결제 대기(CREATED) 상태에서만 가능")
    @ApiResponse(responseCode = "204", description = "변경됨")
    @ApiResponse(responseCode = "409", description = "결제가 완료된 주문")
    @PatchMapping("/{orderId}/shipping-info")
    fun updateShippingInfo(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @PathVariable orderId: Long,
        @RequestBody request: UpdateShippingInfoRequest,
    ): ResponseEntity<Void> {
        orderService.updateShippingInfo(request.toCommand(orderId, memberId))
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "주문 취소", description = "결제 대기·결제 완료 상태에서만 가능 (배송 시작 후 불가)")
    @ApiResponse(responseCode = "204", description = "취소됨")
    @ApiResponse(responseCode = "409", description = "취소할 수 없는 상태")
    @PostMapping("/{orderId}/cancel")
    fun cancelOrder(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @PathVariable orderId: Long,
    ): ResponseEntity<Void> {
        orderService.cancelOrder(cancelOrderCommand(orderId, memberId))
        return ResponseEntity.noContent().build()
    }

    // ---- Query ----

    @Operation(summary = "내 주문 목록", description = "최신순")
    @GetMapping
    fun getMyOrders(@Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long): List<OrderResponse> =
        orderQueryService.getMyOrders(memberId)

    @Operation(summary = "내 주문 상세")
    @ApiResponse(responseCode = "404", description = "없는 주문 또는 다른 회원의 주문")
    @GetMapping("/{orderId}")
    fun getMyOrder(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @PathVariable orderId: Long,
    ): OrderResponse = orderQueryService.getMyOrder(memberId, orderId)

    companion object {
        const val MEMBER_ID = "X-Member-Id"
    }
}
