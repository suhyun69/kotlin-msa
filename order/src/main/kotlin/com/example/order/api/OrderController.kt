package com.example.order.api

import com.example.order.service.OrderService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** 고객 주문 API. 회원 ID 는 게이트웨이가 JWT 에서 꺼내 넣어 주는 X-Member-Id 헤더로 받는다. */
@Tag(name = "Order", description = "주문 API (로그인 필요)")
@RestController
@RequestMapping("/api/v1/orders")
class OrderController(
    private val orderService: OrderService,
) {
    @Operation(summary = "주문 생성", description = "결제 대기(CREATED) 상태로 생성. 총액 = Σ(단가 × 수량)")
    @ApiResponse(responseCode = "201", description = "주문 생성")
    @ApiResponse(responseCode = "400", description = "빈 주문, 수량 0 이하, 중복 상품, 배송지 누락 등")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun createOrder(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @RequestBody request: CreateOrderRequest,
    ): OrderResponse = orderService.createOrder(memberId, request)

    @Operation(summary = "내 주문 목록", description = "최신순")
    @GetMapping
    fun getMyOrders(@Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long): List<OrderResponse> =
        orderService.getMyOrders(memberId)

    @Operation(summary = "내 주문 상세")
    @ApiResponse(responseCode = "404", description = "없는 주문 또는 다른 회원의 주문")
    @GetMapping("/{orderId}")
    fun getMyOrder(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @PathVariable orderId: Long,
    ): OrderResponse = orderService.getMyOrder(memberId, orderId)

    @Operation(summary = "주문 취소", description = "결제 대기·결제 완료 상태에서만 가능 (배송 시작 후 불가)")
    @ApiResponse(responseCode = "409", description = "취소할 수 없는 상태")
    @PostMapping("/{orderId}/cancel")
    fun cancelMyOrder(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @PathVariable orderId: Long,
    ): OrderResponse = orderService.cancelMyOrder(memberId, orderId)

    companion object {
        const val MEMBER_ID = "X-Member-Id"
    }
}
