package com.example.order.api

import com.example.order.service.OrderService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.net.URI

/**
 * 고객 주문 '쓰기' API (CQRS 의 Command 쪽, wikidocs 09.02 · 09.03)
 * 회원 ID 는 게이트웨이가 JWT 에서 꺼내 넣어 주는 X-Member-Id 헤더로 받는다.
 *
 * 요청을 명령(Command)으로 바꿔 OrderService(Command Handler)에 보낸다.
 * 응답에는 주문 내용을 싣지 않는다. (생성은 Location + ID, 변경·취소는 204) 조회는 OrderQueryController
 */
@Tag(name = "Order - Command", description = "주문 생성·변경·취소 (로그인 필요)")
@RestController
@RequestMapping("/api/v1/orders")
class OrderCommandController(
    private val orderService: OrderService,
) {
    @Operation(
        summary = "주문 생성",
        description = "결제 대기(CREATED) 상태로 생성. 총액 = Σ(단가 × 수량). 응답은 새 주문 ID 와 Location 헤더 (상세는 GET 으로 조회)",
    )
    @ApiResponse(responseCode = "201", description = "주문 생성")
    @ApiResponse(responseCode = "400", description = "빈 주문, 수량 0 이하, 중복 상품, 배송지 누락 등")
    @PostMapping
    suspend fun createOrder( // 12.05: suspend → 상품 조회를 기다리는 동안 Tomcat 스레드를 반납 (Spring MVC 비동기 처리)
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

    companion object {
        const val MEMBER_ID = "X-Member-Id"
    }
}
