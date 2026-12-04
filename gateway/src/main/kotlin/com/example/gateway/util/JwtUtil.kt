package com.example.gateway.util

import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.context.config.annotation.RefreshScope
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.util.Date
import javax.crypto.SecretKey

/**
 * JWT 검증 유틸리티. member 서비스(JwtProvider)와 같은 비밀 키(jwt.secret)로 서명을 검증한다.
 * @RefreshScope: /actuator/refresh 후 새 jwt.secret 으로 다시 생성된다. (비밀 키 교체)
 */
@RefreshScope
@Component
class JwtUtil(@Value("\${jwt.secret}") secret: String) {

    // application.yml 의 secret 값을 HMAC-SHA 알고리즘에 맞는 SecretKey 객체로 변환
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
    fun getMemberId(token: String): Long = memberIdOf(getAllClaims(token))

    /** 토큰에서 역할(roles) 정보 추출. 클레임이 없으면 빈 목록 */
    fun getRoles(token: String): List<String> = rolesOf(getAllClaims(token))

    /** 토큰 만료 여부 확인 (만료된 토큰은 파싱 단계에서 예외가 나므로 보조용) */
    fun isTokenExpired(token: String): Boolean = getAllClaims(token).expiration.before(Date())

    // 한 번 파싱한 Claims 에서 꺼내 쓰기 위한 헬퍼 (필터에서 서명 검증을 한 번만 하도록)
    fun memberIdOf(claims: Claims): Long = claims.subject.toLong()

    fun rolesOf(claims: Claims): List<String> =
        (claims[ROLES_CLAIM] as? List<*>)?.map { it.toString() } ?: emptyList()

    companion object {
        const val ROLES_CLAIM = "roles"
    }
}
