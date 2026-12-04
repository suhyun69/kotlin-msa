package com.example.gateway.util

import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.util.Date
import javax.crypto.SecretKey

/**
 * JWT 검증 유틸리티. member 서비스(JwtProvider)와 같은 비밀 키(jwt.secret)로 서명을 검증한다.
 */
@Component
class JwtUtil(@Value("\${jwt.secret}") secret: String) {

    // application.yml 의 secret 값을 HS256 알고리즘에 맞는 SecretKey 객체로 변환
    private val secretKey: SecretKey = Keys.hmacShaKeyFor(secret.toByteArray(StandardCharsets.UTF_8))

    /**
     * 토큰에서 모든 Claim(정보) 추출.
     * 서명 불일치, 형식 오류, 만료(ExpiredJwtException) 시 JwtException 을 던진다.
     */
    fun getAllClaims(token: String): Claims =
        Jwts.parser()
            .verifyWith(secretKey)
            .build()
            .parseSignedClaims(token)
            .payload

    /** 토큰에서 회원 ID(subject) 추출 */
    fun getMemberId(token: String): Long = getAllClaims(token).subject.toLong()

    /** 토큰 만료 여부 확인 (만료된 토큰은 파싱 단계에서 예외가 나므로 보조용) */
    fun isTokenExpired(token: String): Boolean = getAllClaims(token).expiration.before(Date())
}
