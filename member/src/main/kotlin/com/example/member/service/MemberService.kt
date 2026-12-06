package com.example.member.service

import com.example.member.api.AdminMemberResponse
import com.example.member.api.JoinMemberRequest
import com.example.member.api.LoginRequest
import com.example.member.api.LoginResponse
import com.example.member.api.MemberResponse
import com.example.member.api.toAdminResponse
import com.example.member.api.toEntity
import com.example.member.api.toResponse
import com.example.member.auth.InvalidCredentialsException
import com.example.member.auth.JwtProvider
import com.example.member.domain.MemberRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withContext
import org.springframework.dao.DuplicateKeyException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 회원 서비스 (12.03 suspend → 12.04 R2DBC). 리포지토리가 suspend 함수라 DB 접근도 스레드를 막지 않는다.
 * BCrypt 해시·검증은 DB 가 아닌 CPU 작업(수십~수백 ms)이라 여전히 Dispatchers.Default 로 옮긴다.
 */
@Service
class MemberService(
    private val memberRepository: MemberRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtProvider: JwtProvider,
) {

    /**
     * 가입. @Transactional 이 suspend 함수에도 동작한다 (R2DBC 의 리액티브 트랜잭션은 스레드가 아닌 코루틴 컨텍스트를 따라감)
     * 동시에 같은 이메일로 가입하면 둘 다 중복 확인을 통과할 수 있다 → DB 유니크 제약 위반도 409 로 바꾼다.
     */
    @Transactional
    suspend fun join(request: JoinMemberRequest): MemberResponse {
        if (memberRepository.findByEmail(request.email) != null) throw duplicateEmail(request.email)
        val hashed = withContext(Dispatchers.Default) { passwordEncoder.encode(request.password)!! }
        val saved = try {
            memberRepository.save(request.toEntity(hashed))
        } catch (e: DuplicateKeyException) {
            throw duplicateEmail(request.email)
        }
        return saved.toResponse()
    }

    /** 이메일/비밀번호를 검증하고, 성공 시 회원 ID 를 담은 JWT 를 발급한다. */
    suspend fun login(request: LoginRequest): LoginResponse {
        val member = memberRepository.findByEmail(request.email)
            ?: throw InvalidCredentialsException()
        val matches = withContext(Dispatchers.Default) { passwordEncoder.matches(request.password, member.password) }
        if (!matches) throw InvalidCredentialsException()
        return LoginResponse(
            accessToken = jwtProvider.createToken(member.id!!, member.roles),
            expiresIn = jwtProvider.expiresInSeconds,
        )
    }

    /** 전체 회원 목록 (관리자용). 역할 검사는 게이트웨이에서 1차로 수행한다. Flow → List */
    suspend fun getAllMembers(): List<AdminMemberResponse> =
        memberRepository.findAllByOrderById().map { it.toAdminResponse() }.toList()

    suspend fun getMember(memberId: Long): MemberResponse =
        (memberRepository.findById(memberId) ?: throw MemberNotFoundException(memberId)).toResponse()

    private fun duplicateEmail(email: String) = IllegalArgumentException("이미 가입된 이메일입니다: $email")
}

/** 회원 없음 → 404 (JPA 의 EntityNotFoundException 대신: R2DBC 에는 jakarta.persistence 가 없음) */
class MemberNotFoundException(memberId: Long) : RuntimeException("해당 ID의 회원을 찾을 수 없습니다: $memberId")
