package com.example.member.auth

import com.example.member.domain.Member
import com.example.member.domain.MemberRepository
import com.example.member.domain.Role
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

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

    @Transactional
    override fun run(args: ApplicationArguments) {
        if (email.isBlank() || password.isBlank()) return
        if (memberRepository.findByEmail(email) != null) return

        memberRepository.save(
            Member(
                email = email,
                name = "Administrator",
                address = "-",
                password = passwordEncoder.encode(password)!!,
                roles = mutableSetOf(Role.USER, Role.ADMIN),
            ),
        )
        log.info("관리자 계정 생성: {}", email)
    }
}
