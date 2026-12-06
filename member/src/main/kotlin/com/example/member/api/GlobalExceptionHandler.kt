package com.example.member.api

import com.example.member.auth.InvalidCredentialsException
import com.example.member.service.MemberNotFoundException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** 서비스 예외를 500 대신 의미 있는 HTTP 상태로 변환한다. */
@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(MemberNotFoundException::class)
    fun handleNotFound(e: MemberNotFoundException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.message ?: "Not found")

    @ExceptionHandler(IllegalArgumentException::class)
    fun handleConflict(e: IllegalArgumentException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message ?: "Conflict")

    @ExceptionHandler(InvalidCredentialsException::class)
    fun handleInvalidCredentials(e: InvalidCredentialsException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.message ?: "Unauthorized")
}
