package com.example.gateway.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 게이트웨이 인증/인가 설정 (application.yml 의 `security.*`).
 *
 * - publicPaths: 토큰 없이 통과시킬 경로 패턴
 * - requiredRoles: 경로 패턴별로 필요한 역할. 목록 순서대로 처음 일치하는 규칙을 적용하고,
 *   일치하는 규칙이 없으면 인증만 되면 통과한다.
 */
@ConfigurationProperties("security")
data class SecurityProperties(
    val publicPaths: List<String> = emptyList(),
    val requiredRoles: List<RouteRoleConfig> = emptyList(),
)

data class RouteRoleConfig(
    val path: String,
    val role: String,
)
