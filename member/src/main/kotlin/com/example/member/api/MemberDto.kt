package com.example.member.api

import com.example.member.domain.Member

// 회원 가입 요청 DTO
data class JoinMemberRequest(
    val email: String,
    val name: String,
    val address: String,
    // (패스워드 등은 04장 인증에서 추가)
)

// 회원 정보 응답 DTO
data class MemberResponse(
    val id: Long,
    val email: String,
    val name: String,
)

/** DTO -> Entity 변환 */
fun JoinMemberRequest.toEntity(): Member =
    Member(
        email = this.email,
        name = this.name,
        address = this.address,
    )

/** Entity -> DTO 변환 (저장/조회된 엔티티이므로 id는 null이 아님) */
fun Member.toResponse(): MemberResponse =
    MemberResponse(
        id = this.id!!,
        email = this.email,
        name = this.name,
    )
