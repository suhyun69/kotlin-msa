package com.example.shipping.api

import com.example.shipping.domain.ShipmentStatus
import com.example.shipping.service.ShipmentService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

// 관리자 배송 처리 API (게이트웨이가 /api/v1/admin/ 하위 경로에 ADMIN 역할 검사)
@Tag(name = "Admin - Shipment", description = "배송 처리 API (ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/shipments")
class AdminShipmentController(
    private val shipmentService: ShipmentService,
) {
    @Operation(summary = "배송 생성", description = "결제 완료된 주문의 배송을 출고 준비(READY) 상태로 생성. 주문당 하나")
    @ApiResponse(responseCode = "201", description = "생성됨")
    @ApiResponse(responseCode = "409", description = "이미 배송이 있는 주문")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun createShipment(@RequestBody request: CreateShipmentRequest): ShipmentResponse =
        shipmentService.createShipment(request)

    @Operation(summary = "전체 배송 목록", description = "상태로 거를 수 있음. 최신순")
    @GetMapping
    fun getShipments(
        @Parameter(description = "배송 상태") @RequestParam(required = false) status: ShipmentStatus?,
    ): List<ShipmentResponse> = shipmentService.getAllShipments(status)

    @Operation(summary = "발송", description = "택배사·운송장 번호 등록. READY → SHIPPED")
    @ApiResponse(responseCode = "409", description = "출고 준비 상태가 아님")
    @PostMapping("/{shipmentId}/ship")
    fun ship(@PathVariable shipmentId: Long, @RequestBody request: ShipRequest): ShipmentResponse =
        shipmentService.ship(shipmentId, request)

    @Operation(summary = "배송 완료", description = "SHIPPED → DELIVERED")
    @ApiResponse(responseCode = "409", description = "발송 상태가 아님")
    @PostMapping("/{shipmentId}/deliver")
    fun deliver(@PathVariable shipmentId: Long): ShipmentResponse = shipmentService.deliver(shipmentId)

    @Operation(summary = "배송 취소", description = "발송 전(READY)에만 가능")
    @ApiResponse(responseCode = "409", description = "이미 발송됨")
    @PostMapping("/{shipmentId}/cancel")
    fun cancel(@PathVariable shipmentId: Long): ShipmentResponse = shipmentService.cancel(shipmentId)
}
