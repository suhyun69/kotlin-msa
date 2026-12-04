package com.example.gateway

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import java.nio.charset.StandardCharsets
import java.util.Date

/** 테스트용 JWT 생성기 (member 서비스의 JwtProvider 와 같은 방식) */
object TestTokens {
    // application.yml 의 jwt.secret 기본값과 동일
    const val SECRET = "local-dev-secret-key-for-kotlin-msa-must-be-at-least-256-bits"

    fun token(
        memberId: String,
        secret: String = SECRET,
        expiresAt: Date = Date(System.currentTimeMillis() + 60_000),
    ): String =
        Jwts.builder()
            .subject(memberId)
            .issuedAt(Date())
            .expiration(expiresAt)
            .signWith(Keys.hmacShaKeyFor(secret.toByteArray(StandardCharsets.UTF_8)))
            .compact()

    fun bearer(memberId: Long): String = "Bearer ${token(memberId.toString())}"
}
