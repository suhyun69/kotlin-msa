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
import com.example.member.support.BlockingTransactions
import jakarta.persistence.EntityNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.data.domain.Sort
import org.springframework.data.repository.findByIdOrNull
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

/**
 * 회원 서비스 (12.03: suspend 함수). 블로킹 코드가 이벤트 루프 스레드에서 돌지 않게 한다.
 * - DB(JPA): [BlockingTransactions] → Dispatchers.IO + 트랜잭션
 * - BCrypt 해시·검증: CPU 를 수십~수백 ms 쓰므로 Dispatchers.Default (CPU 작업용 스레드 풀)
 */
@Service
class MemberService(
    private val memberRepository: MemberRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtProvider: JwtProvider,
    private val tx: BlockingTransactions,
) {

    suspend fun join(request: JoinMemberRequest): MemberResponse {
        val hashed = withContext(Dispatchers.Default) { passwordEncoder.encode(request.password)!! }
        return tx.write {
            if (memberRepository.findByEmail(request.email) != null) {
                throw IllegalArgumentException("이미 가입된 이메일입니다: ${request.email}")
            }
            memberRepository.save(request.toEntity(hashed)).toResponse()
        }
    }

    /** 이메일/비밀번호를 검증하고, 성공 시 회원 ID 를 담은 JWT 를 발급한다. */
    suspend fun login(request: LoginRequest): LoginResponse {
        val member = tx.read { memberRepository.findByEmail(request.email) }
            ?: throw InvalidCredentialsException()
        val matches = withContext(Dispatchers.Default) { passwordEncoder.matches(request.password, member.password) }
        if (!matches) throw InvalidCredentialsException()
        return LoginResponse(
            accessToken = jwtProvider.createToken(member.id!!, member.roles),
            expiresIn = jwtProvider.expiresInSeconds,
        )
    }

    /** 전체 회원 목록 (관리자용). 역할 검사는 게이트웨이에서 1차로 수행한다. */
    suspend fun getAllMembers(): List<AdminMemberResponse> =
        tx.read { memberRepository.findAll(Sort.by("id")).map { it.toAdminResponse() } }

    suspend fun getMember(memberId: Long): MemberResponse =
        tx.read {
            val member = memberRepository.findByIdOrNull(memberId)
                ?: throw EntityNotFoundException("해당 ID의 회원을 찾을 수 없습니다: $memberId")
            member.toResponse()
        }
}
