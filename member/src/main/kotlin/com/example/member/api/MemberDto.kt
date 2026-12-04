package com.example.member.api

import com.example.member.domain.Member
import java.time.LocalDateTime

// 회원 가입 요청 DTO
data class JoinMemberRequest(
    val email: String,
    val name: String,
    val address: String,
    val password: String,
)

// 회원 정보 응답 DTO
data class MemberResponse(
    val id: Long,
    val email: String,
    val name: String,
)

// 관리자용 회원 정보 응답 DTO
data class AdminMemberResponse(
    val id: Long,
    val email: String,
    val name: String,
    val roles: List<String>,
    val createdAt: LocalDateTime?,
)

// 로그인 요청 DTO
data class LoginRequest(
    val email: String,
    val password: String,
)

// 로그인 응답 DTO: 이후 요청에 'Authorization: Bearer {accessToken}' 으로 사용
data class LoginResponse(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresIn: Long, // 초 단위
)

/** DTO -> Entity 변환 (비밀번호는 해시된 값을 받는다) */
fun JoinMemberRequest.toEntity(encodedPassword: String): Member =
    Member(
        email = this.email,
        name = this.name,
        address = this.address,
        password = encodedPassword,
    )

/** Entity -> DTO 변환 (저장/조회된 엔티티이므로 id는 null이 아님) */
fun Member.toResponse(): MemberResponse =
    MemberResponse(
        id = this.id!!,
        email = this.email,
        name = this.name,
    )

/** Entity -> 관리자용 DTO 변환 */
fun Member.toAdminResponse(): AdminMemberResponse =
    AdminMemberResponse(
        id = this.id!!,
        email = this.email,
        name = this.name,
        roles = this.roles.map { it.name }.sorted(),
        createdAt = this.createdAt,
    )
