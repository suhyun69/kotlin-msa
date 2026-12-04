package com.example.member.api

import com.example.member.TestcontainersConfiguration
import com.example.member.domain.Member
import com.example.member.domain.MemberRepository
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper

/**
 * 통합 테스트: MockMvc 로 HTTP 요청부터 PostgreSQL(Testcontainers) 저장까지 전체 흐름을 검증한다.
 * 생성자 주입은 ProjectConfig 에 등록한 SpringExtension 이 처리한다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class MemberControllerTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val memberRepository: MemberRepository,
) : DescribeSpec({

    beforeEach {
        memberRepository.deleteAll()
    }

    fun join(request: JoinMemberRequest) =
        mockMvc.post("/api/v1/members/join") {
            contentType = MediaType.APPLICATION_JSON
            content = jsonMapper.writeValueAsString(request)
        }

    describe("POST /api/v1/members/join") {
        context("유효한 회원 가입 요청이 주어지면") {
            val request = JoinMemberRequest(
                email = "integration@email.com",
                name = "Integration User",
                address = "Pangyo",
            )

            it("200 OK 와 함께 회원 정보를 반환하고, DB 에 저장된다") {
                join(request).andExpect {
                    status { isOk() }
                    jsonPath("$.id") { exists() } // IDENTITY 값은 테스트 순서에 따라 달라지므로 존재만 검증
                    jsonPath("$.email") { value(request.email) }
                }

                val savedMember = memberRepository.findByEmail(request.email)
                savedMember.shouldNotBeNull()
                savedMember.name shouldBe request.name
                savedMember.createdAt.shouldNotBeNull() // JPA Auditing 동작 확인
            }
        }

        context("이미 가입된 이메일로 요청하면") {
            val request = JoinMemberRequest("dup@email.com", "Dup", "Seoul")

            it("409 Conflict 를 반환한다") {
                memberRepository.save(Member(request.email, "Old", "Busan"))

                join(request).andExpect { status { isConflict() } }
            }
        }
    }

    describe("GET /api/v1/members/{memberId}") {
        context("존재하는 회원 ID 로 요청하면") {
            it("200 OK 와 함께 회원 정보를 반환한다") {
                val saved = memberRepository.save(Member("get@email.com", "Get User", "Seoul"))

                mockMvc.get("/api/v1/members/${saved.id}").andExpect {
                    status { isOk() }
                    jsonPath("$.email") { value("get@email.com") }
                }
            }
        }

        context("존재하지 않는 회원 ID 로 요청하면") {
            it("404 Not Found 를 반환한다") {
                mockMvc.get("/api/v1/members/999999").andExpect { status { isNotFound() } }
            }
        }
    }

    describe("GET /v3/api-docs") {
        it("회원 API 의 OpenAPI 스펙을 반환한다") {
            mockMvc.get("/v3/api-docs").andExpect {
                status { isOk() }
                jsonPath("$.info.title") { value("Member API") }
                jsonPath("$.servers[0].url") { value("/") }
                jsonPath("$.paths['/api/v1/members/join'].post") { exists() }
                jsonPath("$.paths['/api/v1/members/{memberId}'].get") { exists() }
            }
        }
    }
})
