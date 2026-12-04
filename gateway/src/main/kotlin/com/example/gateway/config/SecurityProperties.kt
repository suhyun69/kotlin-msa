package com.example.gateway.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 게이트웨이 인증/인가 설정 (config-repo/gateway-service.yml 의 `security.*`).
 *
 * - publicPaths: 토큰 없이 통과시킬 경로 패턴
 * - requiredRoles: 경로 패턴별로 필요한 역할. 목록 순서대로 처음 일치하는 규칙을 적용하고,
 *   일치하는 규칙이 없으면 인증만 되면 통과한다.
 *
 * 동적 리프레시(/actuator/refresh)로 다시 바인딩될 수 있도록 setter 바인딩(var)을 사용한다.
 * (생성자 바인딩 = 불변 객체는 리프레시해도 값이 바뀌지 않는다)
 */
@ConfigurationProperties("security")
class SecurityProperties {
    var publicPaths: List<String> = emptyList()
    var requiredRoles: List<RouteRoleConfig> = emptyList()
}

class RouteRoleConfig {
    var path: String = ""
    var role: String = ""
}
