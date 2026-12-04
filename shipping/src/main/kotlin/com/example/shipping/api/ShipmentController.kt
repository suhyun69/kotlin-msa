package com.example.shipping.api

import com.example.shipping.service.ShipmentService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 고객 배송 조회 API. 회원 ID 는 게이트웨이가 넣어 주는 X-Member-Id 헤더로 받는다. */
@Tag(name = "Shipment", description = "배송 조회 API (로그인 필요)")
@RestController
@RequestMapping("/api/v1/shipments")
class ShipmentController(
    private val shipmentService: ShipmentService,
) {
    @Operation(summary = "내 배송 목록", description = "주문 ID 로 거를 수 있음. 최신순")
    @GetMapping
    fun getMyShipments(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @Parameter(description = "주문 ID") @RequestParam(required = false) orderId: Long?,
    ): List<ShipmentResponse> = shipmentService.getMyShipments(memberId, orderId)

    @Operation(summary = "내 배송 상세 (배송 추적)")
    @ApiResponse(responseCode = "404", description = "없는 배송 또는 다른 회원의 배송")
    @GetMapping("/{shipmentId}")
    fun getMyShipment(
        @Parameter(hidden = true) @RequestHeader(MEMBER_ID) memberId: Long,
        @PathVariable shipmentId: Long,
    ): ShipmentResponse = shipmentService.getMyShipment(memberId, shipmentId)

    companion object {
        const val MEMBER_ID = "X-Member-Id"
    }
}
