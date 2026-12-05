package com.example.order.api

import com.example.order.api.OrderCommandController.Companion.MEMBER_ID
import com.example.order.service.OrderQueryService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 고객 주문 '읽기' API (CQRS 의 Query 쪽, wikidocs 09.03)
 * 쓰기(OrderCommandController)와 같은 경로를 쓰지만 GET 만 맡는다. 상태를 바꾸지 않는다.
 */
@Tag(name = "Order - Query", description = "주문 조회 (로그인 필요)")
@RestController
@RequestMapping("/api/v1/orders")
class OrderQueryController(
    private val orderQueryService: OrderQueryService,
) {
    @Operation(
        summary = "내 주문 목록",
        description = "최신순. 조회 전용 모델(order_summaries)에서 읽는다: 대표 상품명·항목 수·총액·상태만. " +
            "쓰기 모델의 변경은 비동기로 반영되므로 방금 만든 주문이 잠시 늦게 보일 수 있다 (09.04)",
    )
    @GetMapping
    fun getMyOrders(@Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long): List<OrderSummaryResponse> =
        orderQueryService.getMyOrders(memberId)

    @Operation(summary = "내 주문 상세", description = "주문 항목·배송지까지 (쓰기 모델에서 읽어 항상 최신)")
    @ApiResponse(responseCode = "404", description = "없는 주문 또는 다른 회원의 주문")
    @GetMapping("/{orderId}")
    fun getMyOrder(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @PathVariable orderId: Long,
    ): OrderResponse = orderQueryService.getMyOrder(memberId, orderId)
}
