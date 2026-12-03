package com.example.member.api

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
class MemberControllerTest @Autowired constructor(
    private val mockMvc: MockMvc,
) {
    @Test
    fun `join returns member`() {
        mockMvc.post("/api/v1/members/join") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"hong@example.com","name":"홍길동","address":"서울"}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(1) }
            jsonPath("$.email") { value("hong@example.com") }
        }
    }

    @Test
    fun `getMember returns member`() {
        mockMvc.get("/api/v1/members/7").andExpect {
            status { isOk() }
            jsonPath("$.id") { value(7) }
        }
    }
}
