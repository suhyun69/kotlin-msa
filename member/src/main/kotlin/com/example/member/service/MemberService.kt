package com.example.member.service

import com.example.member.api.JoinMemberRequest
import com.example.member.api.LoginRequest
import com.example.member.api.LoginResponse
import com.example.member.api.AdminMemberResponse
import com.example.member.api.MemberResponse
import com.example.member.api.toEntity
import com.example.member.api.toAdminResponse
import com.example.member.api.toResponse
import com.example.member.auth.InvalidCredentialsException
import com.example.member.auth.JwtProvider
import com.example.member.domain.MemberRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.data.domain.Sort
import org.springframework.data.repository.findByIdOrNull
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class MemberService(
    private val memberRepository: MemberRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtProvider: JwtProvider,
) {

    @Transactional
    fun join(request: JoinMemberRequest): MemberResponse {
        if (memberRepository.findByEmail(request.email) != null) {
            throw IllegalArgumentException("이미 가입된 이메일입니다: ${request.email}")
        }
        val savedMember = memberRepository.save(request.toEntity(passwordEncoder.encode(request.password)!!))
        return savedMember.toResponse()
    }

    /** 이메일/비밀번호를 검증하고, 성공 시 회원 ID 를 담은 JWT 를 발급한다. */
    fun login(request: LoginRequest): LoginResponse {
        val member = memberRepository.findByEmail(request.email)
            ?: throw InvalidCredentialsException()
        if (!passwordEncoder.matches(request.password, member.password)) {
            throw InvalidCredentialsException()
        }
        return LoginResponse(
            accessToken = jwtProvider.createToken(member.id!!, member.roles),
            expiresIn = jwtProvider.expiresInSeconds,
        )
    }

    /** 전체 회원 목록 (관리자용). 역할 검사는 게이트웨이에서 1차로 수행한다. */
    fun getAllMembers(): List<AdminMemberResponse> =
        memberRepository.findAll(Sort.by("id")).map { it.toAdminResponse() }

    fun getMember(memberId: Long): MemberResponse {
        val member = memberRepository.findByIdOrNull(memberId)
            ?: throw EntityNotFoundException("해당 ID의 회원을 찾을 수 없습니다: $memberId")
        return member.toResponse()
    }
}
