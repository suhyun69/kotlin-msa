package com.example.product.api

import com.example.product.service.ProductService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.web.PageableDefault
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

// 관리자용 상품 관리 API (게이트웨이가 /api/v1/admin/ 하위 경로에 ADMIN 역할 검사)
@Tag(name = "Admin - Product", description = "상품 관리 API (ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/products")
class AdminProductController(
    private val productService: ProductService,
) {
    @Operation(summary = "전체 상품 목록", description = "판매 중지 상품 포함")
    @GetMapping
    fun getProducts(
        @ParameterObject @PageableDefault(size = 20, sort = ["id"], direction = Sort.Direction.DESC) pageable: Pageable,
    ): PageResponse<ProductResponse> = productService.getAllProducts(pageable)

    @Operation(summary = "상품 등록")
    @ApiResponse(responseCode = "201", description = "등록 성공")
    @ApiResponse(responseCode = "400", description = "잘못된 입력 (빈 상품명, 음수 가격·재고)")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun createProduct(@RequestBody request: ProductRequest): ProductResponse = productService.createProduct(request)

    @Operation(summary = "상품 정보 수정", description = "상품명·설명·가격 (재고는 별도 API)")
    @PutMapping("/{productId}")
    fun updateProduct(@PathVariable productId: Long, @RequestBody request: ProductRequest): ProductResponse =
        productService.updateProduct(productId, request)

    @Operation(summary = "재고 수량 변경", description = "입고·재고 조정")
    @PatchMapping("/{productId}/stock")
    fun changeStock(@PathVariable productId: Long, @RequestBody request: ChangeStockRequest): ProductResponse =
        productService.changeStock(productId, request)

    @Operation(summary = "판매 상태 변경", description = "ON_SALE(판매 중) / STOPPED(판매 중지)")
    @PatchMapping("/{productId}/status")
    fun changeStatus(@PathVariable productId: Long, @RequestBody request: ChangeStatusRequest): ProductResponse =
        productService.changeStatus(productId, request)
}
