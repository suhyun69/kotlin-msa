package com.example.member.auth

import com.example.member.domain.Member
import com.example.member.domain.MemberRepository
import com.example.member.domain.Role
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component

/**
 * 기동 시 관리자(ADMIN) 계정을 만든다. 가입 API 는 항상 USER 로만 가입시키므로,
 * ADMIN 은 환경변수(ADMIN_EMAIL, ADMIN_PASSWORD)로만 생성한다. 값이 없으면 아무것도 하지 않는다.
 */
@Component
class AdminInitializer(
    private val memberRepository: MemberRepository,
    private val passwordEncoder: PasswordEncoder,
    @Value("\${admin.email:}") private val email: String,
    @Value("\${admin.password:}") private val password: String,
) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    // ApplicationRunner 는 일반 함수라 suspend 리포지토리를 runBlocking 으로 부른다 (기동 시 1회, 요청 처리 스레드가 아님)
    override fun run(args: ApplicationArguments) {
        if (email.isBlank() || password.isBlank()) return
        runBlocking { createAdmin() }
    }

    private suspend fun createAdmin() {
        if (memberRepository.findByEmail(email) != null) return

        memberRepository.save(
            Member(
                email = email,
                name = "Administrator",
                address = "-",
                password = passwordEncoder.encode(password)!!,
                roles = setOf(Role.USER, Role.ADMIN),
            ),
        )
        log.info("관리자 계정 생성: {}", email)
    }
}
