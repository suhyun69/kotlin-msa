package com.example.order.api

import com.example.order.client.ProductServiceUnavailableException
import jakarta.persistence.EntityNotFoundException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * 서비스 예외를 500 대신 의미 있는 HTTP 상태로 변환한다.
 * - EntityNotFoundException: 없는 리소스 (또는 다른 회원의 리소스) → 404
 * - IllegalArgumentException: 잘못된 입력 (require 실패) → 400
 * - IllegalStateException: 현재 상태에서 할 수 없는 작업 (check 실패: 재고 부족, 취소 불가 등) → 409
 * - X-Member-Id 헤더 없음: 게이트웨이를 거치지 않은 요청 → 401
 * - ProductServiceUnavailableException: 상품 서비스 장애 (서킷 OPEN 등) → 503
 */
@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(EntityNotFoundException::class)
    fun handleNotFound(e: EntityNotFoundException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.message ?: "Not found")

    @ExceptionHandler(IllegalArgumentException::class)
    fun handleBadRequest(e: IllegalArgumentException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message ?: "Bad request")

    @ExceptionHandler(IllegalStateException::class)
    fun handleConflict(e: IllegalStateException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message ?: "Conflict")

    @ExceptionHandler(MissingRequestHeaderException::class)
    fun handleMissingHeader(e: MissingRequestHeaderException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "인증 정보(${e.headerName})가 없습니다. 게이트웨이를 통해 호출하세요.")

    @ExceptionHandler(ProductServiceUnavailableException::class)
    fun handleUnavailable(e: ProductServiceUnavailableException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.message ?: "Service unavailable")
}
