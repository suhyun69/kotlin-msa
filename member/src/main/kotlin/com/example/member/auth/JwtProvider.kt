package com.example.member.auth

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.Date
import javax.crypto.SecretKey

/**
 * JWT 발급기. subject 에 회원 ID 를 담는다.
 * 게이트웨이(JwtUtil)와 같은 비밀 키(jwt.secret)를 사용해야 검증이 통과한다.
 */
@Component
class JwtProvider(
    @Value("\${jwt.secret}") secret: String,
    @Value("\${jwt.expiration:PT1H}") private val expiration: Duration,
) {
    private val secretKey: SecretKey = Keys.hmacShaKeyFor(secret.toByteArray(StandardCharsets.UTF_8))

    val expiresInSeconds: Long get() = expiration.toSeconds()

    fun createToken(memberId: Long, now: Date = Date()): String =
        Jwts.builder()
            .subject(memberId.toString())
            .issuedAt(now)
            .expiration(Date(now.time + expiration.toMillis()))
            .signWith(secretKey)
            .compact()
}
