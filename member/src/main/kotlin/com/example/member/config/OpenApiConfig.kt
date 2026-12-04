package com.example.member.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.servers.Server
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {

    @Bean
    fun openApi(): OpenAPI =
        OpenAPI()
            .info(
                Info()
                    .title("Member API")
                    .description("회원 서비스 API")
                    .version("v1"),
            )
            // 상대 경로 서버: 게이트웨이 Swagger UI에서 "Try it out" 시 게이트웨이(현재 호스트)로 호출된다.
            .servers(listOf(Server().url("/")))
}
