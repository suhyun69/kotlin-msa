package com.example.member.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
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
            // Swagger UI "Authorize" 버튼으로 로그인 API 에서 받은 JWT 를 입력할 수 있게 한다.
            .components(
                Components().addSecuritySchemes(
                    BEARER_AUTH,
                    SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT"),
                ),
            )
            // 기본은 인증 필요. 공개 API(가입/로그인)는 @SecurityRequirements 로 제외
            .addSecurityItem(SecurityRequirement().addList(BEARER_AUTH))

    companion object {
        const val BEARER_AUTH = "bearerAuth"
    }
}
