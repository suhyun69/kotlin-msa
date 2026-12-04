package com.example.product.api

import com.example.product.service.ProductService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.web.PageableDefault
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 고객용 상품 조회 API (로그인 없이 공개) */
@Tag(name = "Product", description = "상품 조회 API (공개)")
@RestController
@RequestMapping("/api/v1/products")
class ProductController(
    private val productService: ProductService,
) {
    @Operation(summary = "판매 중인 상품 목록", description = "판매 중(ON_SALE)인 상품만, 상품명 검색 가능. 기본 최신순")
    @SecurityRequirements
    @GetMapping
    fun getProducts(
        @Parameter(description = "상품명 검색어") @RequestParam(required = false) keyword: String?,
        @ParameterObject @PageableDefault(size = 20, sort = ["id"], direction = Sort.Direction.DESC) pageable: Pageable,
    ): PageResponse<ProductResponse> = productService.getOnSaleProducts(keyword, pageable)

    @Operation(summary = "상품 상세 조회")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @ApiResponse(responseCode = "404", description = "상품 없음")
    @GetMapping("/{productId}")
    fun getProduct(@PathVariable productId: Long): ProductResponse = productService.getProduct(productId)
}
