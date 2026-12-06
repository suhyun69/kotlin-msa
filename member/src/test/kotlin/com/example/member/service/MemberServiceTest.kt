package com.example.member.service

import com.example.member.api.JoinMemberRequest
import com.example.member.api.LoginRequest
import com.example.member.auth.InvalidCredentialsException
import com.example.member.auth.JwtProvider
import com.example.member.domain.Member
import com.example.member.domain.MemberRepository
import com.example.member.domain.Role
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import io.mockk.coVerify
import org.springframework.dao.DuplicateKeyException
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.test.util.ReflectionTestUtils
import java.time.Duration

/** 단위 테스트: MemberRepository 를 MockK 로 대체하고 MemberService 로직만 검증한다. (서비스가 suspend 함수라도 Kotest 테스트 블록은 코루틴이라 그대로 호출) */
private const val SECRET = "test-secret-key-for-unit-tests-must-be-at-least-256-bits"

class MemberServiceTest : BehaviorSpec({
    val memberRepository = mockk<MemberRepository>()
    val passwordEncoder = BCryptPasswordEncoder()
    val jwtProvider = JwtProvider(SECRET, Duration.ofHours(1))
    // 단위 테스트라 @Transactional 프록시 없이 서비스 로직만 본다. suspend 리포지토리는 coEvery/coVerify 로 모킹
    val memberService = MemberService(memberRepository, passwordEncoder, jwtProvider)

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
            password = "password123",
        )
        val saved = slot<Member>()
        coEvery { memberRepository.findByEmail(request.email) } returns null
        coEvery { memberRepository.save(capture(saved)) } answers { firstArg<Member>().withId(1L) }

        When("회원 가입을 시도하면") {
            val response = memberService.join(request)

            Then("회원 정보가 반환되고, ID 는 1 이어야 한다") {
                response.id shouldBe 1L
                response.email shouldBe request.email
                coVerify(exactly = 1) { memberRepository.save(any()) }
            }

            Then("가입한 회원은 USER 역할만 가진다") {
                saved.captured.roles shouldBe setOf(Role.USER)
            }

            Then("비밀번호는 평문이 아닌 BCrypt 해시로 저장된다") {
                (saved.captured.password == request.password) shouldBe false
                passwordEncoder.matches(request.password, saved.captured.password) shouldBe true
            }
        }
    }

    Given("이미 존재하는 이메일로 회원 가입 요청이 주어졌을 때") {
        val request = JoinMemberRequest("duplicate@email.com", "Test", "Seoul", "password123")
        coEvery { memberRepository.findByEmail(request.email) } returns
            Member("duplicate@email.com", "Old", "Busan", "hash")

        When("회원 가입을 시도하면") {
            Then("IllegalArgumentException 예외가 발생해야 한다") {
                val exception = shouldThrow<IllegalArgumentException> {
                    memberService.join(request)
                }
                exception.message shouldBe "이미 가입된 이메일입니다: ${request.email}"
                coVerify(exactly = 0) { memberRepository.save(any()) }
            }
        }
    }

    Given("중복 확인을 통과한 뒤 같은 이메일이 먼저 저장되었을 때 (동시 가입)") {
        val request = JoinMemberRequest("race@email.com", "Race", "Seoul", "password123")
        coEvery { memberRepository.findByEmail(request.email) } returns null
        coEvery { memberRepository.save(any()) } throws DuplicateKeyException("members_email_key")

        When("회원 가입을 시도하면") {
            Then("DB 유니크 제약 위반도 IllegalArgumentException(409) 으로 바뀐다") {
                val exception = shouldThrow<IllegalArgumentException> { memberService.join(request) }
                exception.message shouldBe "이미 가입된 이메일입니다: ${request.email}"
            }
        }
    }

    Given("가입된 회원이 있을 때") {
        val member = Member(
            "login@email.com", "Login", "Seoul", passwordEncoder.encode("password123")!!,
            roles = setOf(Role.USER, Role.ADMIN),
        ).withId(5L)
        // afterTest 에서 Mock 이 초기화되므로, 각 When 시작 전에 다시 정의한다.
        beforeContainer {
            coEvery { memberRepository.findByEmail("login@email.com") } returns member
            coEvery { memberRepository.findByEmail("nobody@email.com") } returns null
        }

        When("올바른 이메일/비밀번호로 로그인하면") {
            val response = memberService.login(LoginRequest("login@email.com", "password123"))

            Then("회원 ID 를 subject 로, 역할을 roles 클레임으로 담은 JWT 가 발급된다") {
                response.accessToken.shouldNotBeBlank()
                response.tokenType shouldBe "Bearer"
                response.expiresIn shouldBe 3600L

                val claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(SECRET.toByteArray())).build()
                    .parseSignedClaims(response.accessToken).payload
                claims.subject shouldBe "5"
                claims["roles"] shouldBe listOf("ADMIN", "USER")
            }
        }

        When("비밀번호가 틀리면") {
            Then("InvalidCredentialsException 예외가 발생한다") {
                shouldThrow<InvalidCredentialsException> {
                    memberService.login(LoginRequest("login@email.com", "wrong"))
                }
            }
        }

        When("존재하지 않는 이메일이면") {
            Then("InvalidCredentialsException 예외가 발생한다 (어느 쪽이 틀렸는지 노출하지 않음)") {
                shouldThrow<InvalidCredentialsException> {
                    memberService.login(LoginRequest("nobody@email.com", "password123"))
                }
            }
        }
    }

    Given("존재하는 회원 ID 가 주어졌을 때") {
        coEvery { memberRepository.findById(7L) } returns
            Member("found@email.com", "Found", "Seoul", "hash").withId(7L)

        When("회원을 조회하면") {
            val response = memberService.getMember(7L)

            Then("회원 정보가 반환된다") {
                response.id shouldBe 7L
                response.email shouldBe "found@email.com"
            }
        }
    }

    Given("존재하지 않는 회원 ID 가 주어졌을 때") {
        coEvery { memberRepository.findById(999L) } returns null

        When("회원을 조회하면") {
            Then("MemberNotFoundException 예외가 발생해야 한다") {
                val exception = shouldThrow<MemberNotFoundException> {
                    memberService.getMember(999L)
                }
                exception.message shouldBe "해당 ID의 회원을 찾을 수 없습니다: 999"
            }
        }
    }
})
