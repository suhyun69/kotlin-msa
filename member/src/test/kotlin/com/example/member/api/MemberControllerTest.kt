package com.example.member.api

import com.example.member.TestcontainersConfiguration
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class MemberControllerTest @Autowired constructor(
    private val mockMvc: MockMvc,
) {
    private fun join(email: String) =
        mockMvc.post("/api/v1/members/join") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","name":"홍길동","address":"서울"}"""
        }

    @Test
    fun `join then getMember`() {
        val body = join("hong@example.com").andExpect {
            status { isOk() }
            jsonPath("$.email") { value("hong@example.com") }
        }.andReturn().response.contentAsString

        val id = Regex("\"id\":(\\d+)").find(body)!!.groupValues[1]

        mockMvc.get("/api/v1/members/$id").andExpect {
            status { isOk() }
            jsonPath("$.name") { value("홍길동") }
        }
    }

    @Test
    fun `duplicate email returns 409`() {
        join("dup@example.com").andExpect { status { isOk() } }
        join("dup@example.com").andExpect { status { isConflict() } }
    }

    @Test
    fun `unknown member returns 404`() {
        mockMvc.get("/api/v1/members/999999").andExpect { status { isNotFound() } }
    }
}
