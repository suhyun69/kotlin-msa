package com.example.member.auth

import com.example.member.domain.Member
import com.example.member.domain.MemberRepository
import com.example.member.domain.Role
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import io.mockk.coVerify
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder

class AdminInitializerTest : DescribeSpec({
    val memberRepository = mockk<MemberRepository>()
    val passwordEncoder = BCryptPasswordEncoder()
    val args = DefaultApplicationArguments()

    afterTest { clearMocks(memberRepository) }

    describe("관리자 계정 초기화") {
        it("설정된 관리자가 없으면 USER, ADMIN 역할로 생성한다") {
            val saved = slot<Member>()
            coEvery { memberRepository.findByEmail("admin@example.com") } returns null
            coEvery { memberRepository.save(capture(saved)) } answers { firstArg() }

            AdminInitializer(memberRepository, passwordEncoder, "admin@example.com", "admin1234").run(args)

            saved.captured.email shouldBe "admin@example.com"
            saved.captured.roles shouldBe setOf(Role.USER, Role.ADMIN)
            passwordEncoder.matches("admin1234", saved.captured.password) shouldBe true
        }

        it("이미 존재하면 생성하지 않는다") {
            coEvery { memberRepository.findByEmail("admin@example.com") } returns
                Member("admin@example.com", "Admin", "-", "hash")

            AdminInitializer(memberRepository, passwordEncoder, "admin@example.com", "admin1234").run(args)

            coVerify(exactly = 0) { memberRepository.save(any()) }
        }

        it("설정값이 비어 있으면 아무것도 하지 않는다") {
            AdminInitializer(memberRepository, passwordEncoder, "", "").run(args)

            coVerify(exactly = 0) { memberRepository.findByEmail(any()) }
            coVerify(exactly = 0) { memberRepository.save(any()) }
        }
    }
})
