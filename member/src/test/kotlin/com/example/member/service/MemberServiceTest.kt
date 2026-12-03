package com.example.member.service

import com.example.member.api.JoinMemberRequest
import com.example.member.domain.Member
import com.example.member.domain.MemberRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import jakarta.persistence.EntityNotFoundException
import org.springframework.test.util.ReflectionTestUtils
import java.util.Optional

/** 단위 테스트: MemberRepository 를 MockK 로 대체하고 MemberService 로직만 검증한다. */
class MemberServiceTest : BehaviorSpec({
    val memberRepository = mockk<MemberRepository>()
    val memberService = MemberService(memberRepository)

    afterTest {
        clearMocks(memberRepository)
    }

    // id 는 DB 가 생성하는 값이라 setter 가 없으므로, 테스트에서는 리플렉션으로 채운다.
    fun Member.withId(id: Long): Member = apply { ReflectionTestUtils.setField(this, "id", id) }

    Given("회원 가입 요청 정보가 주어졌을 때") {
        val request = JoinMemberRequest(
            email = "test@email.com",
            name = "Test User",
            address = "Seoul",
        )
        every { memberRepository.findByEmail(request.email) } returns null
        every { memberRepository.save(any()) } answers { firstArg<Member>().withId(1L) }

        When("회원 가입을 시도하면") {
            val response = memberService.join(request)

            Then("회원 정보가 반환되고, ID 는 1 이어야 한다") {
                response.id shouldBe 1L
                response.email shouldBe request.email
                verify(exactly = 1) { memberRepository.save(any()) }
            }
        }
    }

    Given("이미 존재하는 이메일로 회원 가입 요청이 주어졌을 때") {
        val request = JoinMemberRequest("duplicate@email.com", "Test", "Seoul")
        every { memberRepository.findByEmail(request.email) } returns
            Member("duplicate@email.com", "Old", "Busan")

        When("회원 가입을 시도하면") {
            Then("IllegalArgumentException 예외가 발생해야 한다") {
                val exception = shouldThrow<IllegalArgumentException> {
                    memberService.join(request)
                }
                exception.message shouldBe "이미 가입된 이메일입니다: ${request.email}"
                verify(exactly = 0) { memberRepository.save(any()) }
            }
        }
    }

    Given("존재하는 회원 ID 가 주어졌을 때") {
        // findByIdOrNull 은 확장 함수(static)라 모킹 불가 → 내부에서 호출하는 findById 를 모킹
        every { memberRepository.findById(7L) } returns
            Optional.of(Member("found@email.com", "Found", "Seoul").withId(7L))

        When("회원을 조회하면") {
            val response = memberService.getMember(7L)

            Then("회원 정보가 반환된다") {
                response.id shouldBe 7L
                response.email shouldBe "found@email.com"
            }
        }
    }

    Given("존재하지 않는 회원 ID 가 주어졌을 때") {
        every { memberRepository.findById(999L) } returns Optional.empty()

        When("회원을 조회하면") {
            Then("EntityNotFoundException 예외가 발생해야 한다") {
                val exception = shouldThrow<EntityNotFoundException> {
                    memberService.getMember(999L)
                }
                exception.message shouldBe "해당 ID의 회원을 찾을 수 없습니다: 999"
            }
        }
    }
})
