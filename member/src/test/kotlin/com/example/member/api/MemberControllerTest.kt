package com.example.member.api

import com.example.member.TestcontainersConfiguration
import com.example.member.domain.Member
import com.example.member.domain.MemberRepository
import com.example.member.domain.Role
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.boot.web.context.reactive.ReactiveWebApplicationContext
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Import
import org.springframework.test.web.reactive.server.WebTestClient

/**
 * 통합 테스트: WebTestClient 로 HTTP 요청부터 PostgreSQL(Testcontainers) 저장까지 전체 흐름을 검증한다.
 * 생성자 주입은 ProjectConfig 에 등록한 SpringExtension 이 처리한다.
 * (12.03 WebFlux 전환: MockMvc 는 서블릿 전용이라 WebTestClient 를 쓴다. @SpringBootTest 기본(MOCK) 환경에서도 서버 없이 바인딩)
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureWebTestClient
class MemberControllerTest(
    private val client: WebTestClient,
    private val applicationContext: ApplicationContext,
    private val memberRepository: MemberRepository,
) : DescribeSpec({

    beforeEach {
        memberRepository.deleteAll()
    }

    fun join(request: JoinMemberRequest) =
        client.post().uri("/api/v1/members/join").bodyValue(request).exchange()

    describe("POST /api/v1/members/join") {
        context("유효한 회원 가입 요청이 주어지면") {
            val request = JoinMemberRequest(
                email = "integration@email.com",
                name = "Integration User",
                address = "Pangyo",
                password = "password123",
            )

            it("200 OK 와 함께 회원 정보를 반환하고, DB 에 저장된다") {
                join(request).expectStatus().isOk
                    .expectBody()
                    .jsonPath("$.id").exists() // IDENTITY 값은 테스트 순서에 따라 달라지므로 존재만 검증
                    .jsonPath("$.email").isEqualTo(request.email)

                val savedMember = memberRepository.findByEmail(request.email)
                savedMember.shouldNotBeNull()
                savedMember.name shouldBe request.name
                savedMember.createdAt.shouldNotBeNull() // JPA Auditing 동작 확인
                savedMember.password shouldNotBe request.password // 해시로 저장
            }
        }

        context("이미 가입된 이메일로 요청하면") {
            val request = JoinMemberRequest("dup@email.com", "Dup", "Seoul", "password123")

            it("409 Conflict 를 반환한다") {
                memberRepository.save(Member(request.email, "Old", "Busan", "hash"))

                join(request).expectStatus().isEqualTo(409)
            }
        }
    }

    describe("POST /api/v1/members/login") {
        fun login(email: String, password: String) =
            client.post().uri("/api/v1/members/login").bodyValue(LoginRequest(email, password)).exchange()

        context("가입한 이메일/비밀번호로 로그인하면") {
            it("200 OK 와 함께 accessToken 을 반환한다") {
                join(JoinMemberRequest("login@email.com", "Login", "Seoul", "password123")).expectStatus().isOk

                login("login@email.com", "password123").expectStatus().isOk
                    .expectBody()
                    .jsonPath("$.accessToken").isNotEmpty()
                    .jsonPath("$.tokenType").isEqualTo("Bearer")
            }
        }

        context("비밀번호가 틀리면") {
            it("401 Unauthorized 를 반환한다") {
                join(JoinMemberRequest("login2@email.com", "Login", "Seoul", "password123")).expectStatus().isOk
                login("login2@email.com", "wrong").expectStatus().isUnauthorized
            }
        }
    }

    describe("GET /api/v1/members/me") {
        it("게이트웨이가 넣어준 X-Member-Id 헤더로 회원을 조회한다") {
            val saved = memberRepository.save(Member("me@email.com", "Me", "Seoul", "hash"))

            client.get().uri("/api/v1/members/me").header("X-Member-Id", "${saved.id}").exchange()
                .expectStatus().isOk
                .expectBody().jsonPath("$.email").isEqualTo("me@email.com")
        }

        it("X-Member-Id 헤더가 없으면 400 (게이트웨이를 거치지 않은 호출)") {
            client.get().uri("/api/v1/members/me").exchange().expectStatus().isBadRequest
        }
    }

    describe("GET /api/v1/admin/members") {
        it("전체 회원 목록을 역할과 함께 반환한다 (역할 검사는 게이트웨이 담당)") {
            memberRepository.save(Member("user@email.com", "User", "Seoul", "hash"))
            memberRepository.save(
                Member("admin@email.com", "Admin", "Seoul", "hash", roles = mutableSetOf(Role.USER, Role.ADMIN)),
            )

            client.get().uri("/api/v1/admin/members").exchange()
                .expectStatus().isOk
                .expectBody()
                .jsonPath("$.length()").isEqualTo(2)
                .jsonPath("$[0].email").isEqualTo("user@email.com")
                .jsonPath("$[0].roles.length()").isEqualTo(1)
                .jsonPath("$[0].roles[0]").isEqualTo("USER")
                .jsonPath("$[1].roles.length()").isEqualTo(2)
                .jsonPath("$[1].roles[0]").isEqualTo("ADMIN")
        }
    }

    describe("GET /api/v1/members/{memberId}") {
        context("존재하는 회원 ID 로 요청하면") {
            it("200 OK 와 함께 회원 정보를 반환한다") {
                val saved = memberRepository.save(Member("get@email.com", "Get User", "Seoul", "hash"))

                client.get().uri("/api/v1/members/${saved.id}").exchange()
                    .expectStatus().isOk
                    .expectBody().jsonPath("$.email").isEqualTo("get@email.com")
            }
        }

        context("존재하지 않는 회원 ID 로 요청하면") {
            it("404 Not Found 를 반환한다") {
                client.get().uri("/api/v1/members/999999").exchange()
                    .expectStatus().isNotFound
                    .expectBody().jsonPath("$.detail").isEqualTo("해당 ID의 회원을 찾을 수 없습니다: 999999") // ProblemDetail
            }
        }
    }

    describe("WebFlux + 코루틴 (12.03)") {
        it("Tomcat(서블릿)이 아닌 리액티브 웹 애플리케이션으로 뜬다") {
            (applicationContext is ReactiveWebApplicationContext) shouldBe true
        }
    }

    describe("GET /v3/api-docs") {
        it("회원 API 의 OpenAPI 스펙을 반환한다") {
            client.get().uri("/v3/api-docs").exchange()
                .expectStatus().isOk
                .expectBody()
                .jsonPath("$.info.title").isEqualTo("Member API")
                .jsonPath("$.servers[0].url").isEqualTo("/")
                .jsonPath("$.paths['/api/v1/members/join'].post").exists()
                .jsonPath("$.paths['/api/v1/members/{memberId}'].get").exists()
                .jsonPath("$.paths['/api/v1/members/login'].post").exists()
                .jsonPath("$.components.securitySchemes.bearerAuth.scheme").isEqualTo("bearer")
        }
    }
})
