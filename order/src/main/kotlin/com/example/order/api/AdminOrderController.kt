package com.example.order.api

import com.example.order.domain.OrderStatus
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
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

// 관리자 주문 관리 API (게이트웨이가 /api/v1/admin/ 하위 경로에 ADMIN 역할 검사)
@Tag(name = "Admin - Order", description = "주문 관리 API (ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/orders")
class AdminOrderController(
    private val orderService: OrderService,
    private val orderQueryService: OrderQueryService,
) {
    @Operation(summary = "전체 주문 목록", description = "상태로 거를 수 있음. 최신순")
    @GetMapping
    fun getOrders(
        @Parameter(description = "주문 상태") @RequestParam(required = false) status: OrderStatus?,
    ): List<OrderResponse> = orderQueryService.getAllOrders(status)

    @Operation(
        summary = "주문 상태 변경",
        description = "허용 전이: CREATED→PAID/CANCELLED, PAID→SHIPPING/CANCELLED, SHIPPING→DELIVERED. " +
            "지금은 결제·배송 서비스와 연동 전이라 수동으로 진행한다. PAID 가 되면 결제 완료 이벤트 발행",
    )
    @ApiResponse(responseCode = "204", description = "변경됨")
    @ApiResponse(responseCode = "409", description = "허용되지 않은 상태 전이")
    @PatchMapping("/{orderId}/status")
    fun changeStatus(@PathVariable orderId: Long, @RequestBody request: ChangeOrderStatusRequest): ResponseEntity<Void> {
        orderService.changeStatus(request.toCommand(orderId))
        return ResponseEntity.noContent().build()
    }
}
