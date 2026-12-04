package com.example.config

import io.kotest.core.spec.style.DescribeSpec
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.hasSize
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get

/**
 * Config Server 테스트: /{application}/{profile} 요청에
 * 서비스 전용 설정({서비스명}.yml)과 공통 설정(application.yml)을 함께 돌려주는지 검증한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConfigServerTest(
    private val mockMvc: MockMvc,
) : DescribeSpec({

    describe("GET /{application}/default") {
        it("member-service 는 전용 설정 + 공통 설정을 받는다 (전용 설정이 먼저 = 우선순위 높음)") {
            mockMvc.get("/member-service/default").andExpect {
                status { isOk() }
                jsonPath("$.name") { value("member-service") }
                jsonPath("$.propertySources", hasSize<Any>(2))
                jsonPath("$.propertySources[0].name") { value("classpath:/config-repo/member-service.yml") }
                jsonPath("$.propertySources[0].source['server.port']") { value(8080) }
                jsonPath("$.propertySources[1].name") { value("classpath:/config-repo/application.yml") }
                jsonPath("$.propertySources[1].source['jwt.secret']") { exists() }
                // DB 서비스 공통 설정(JPA·Flyway)은 application.yml 에 한 번만
                jsonPath("$.propertySources[1].source['spring.jpa.hibernate.ddl-auto']") { value("validate") }
            }
        }

        it("gateway-service 는 라우팅·보안 설정을 받는다") {
            mockMvc.get("/gateway-service/default").andExpect {
                status { isOk() }
                jsonPath("$.propertySources[0].source['spring.cloud.gateway.server.webflux.routes[0].id']") {
                    value("member-service-route")
                }
                jsonPath("$.propertySources[0].source['spring.cloud.consul.discovery.query-passing']") { value(true) }
                jsonPath("$.propertySources[0].source['security.public-paths[1]']") { value("/api/v1/members/login") }
            }
        }

        it("플레이스홀더는 해석하지 않고 그대로 내려준다 (클라이언트가 자신의 환경변수로 해석)") {
            mockMvc.get("/member-service/default").andExpect {
                jsonPath("$.propertySources[0].source['spring.datasource.url']") {
                    value("\${DB_URL:jdbc:postgresql://localhost:5433/member}")
                }
            }
        }

        it("프로파일별 파일은 더 구체적일수록 앞(우선순위 높음): 서비스-프로파일 > 공통-프로파일 > 서비스 > 공통") {
            mockMvc.get("/member-service/prod").andExpect {
                status { isOk() }
                jsonPath("$.profiles[0]") { value("prod") }
                jsonPath("$.propertySources", hasSize<Any>(4))
                jsonPath("$.propertySources[0].name") { value("classpath:/config-repo/member-service-prod.yml") }
                jsonPath("$.propertySources[1].name") { value("classpath:/config-repo/application-prod.yml") }
                jsonPath("$.propertySources[2].name") { value("classpath:/config-repo/member-service.yml") }
                jsonPath("$.propertySources[3].name") { value("classpath:/config-repo/application.yml") }
            }
        }

        it("prod 는 비밀 키·DB 정보에 기본값이 없고, refresh 엔드포인트를 열지 않는다") {
            mockMvc.get("/member-service/prod").andExpect {
                // 비밀 키·DB 접속 정보는 모든 서비스 공통이므로 application-prod.yml 에
                jsonPath("$.propertySources[1].source['spring.datasource.url']") { value("\${DB_URL}") }
                jsonPath("$.propertySources[1].source['jwt.secret']") { value("\${JWT_SECRET}") }
                jsonPath("$.propertySources[3].source['management.endpoints.web.exposure.include']") {
                    value("health, info")
                }
            }
        }

        it("dev 는 관리자 기본 계정과 refresh/busrefresh 엔드포인트를 연다") {
            mockMvc.get("/member-service/dev").andExpect {
                jsonPath("$.propertySources[0].name") { value("classpath:/config-repo/member-service-dev.yml") }
                jsonPath("$.propertySources[0].source['admin.email']") { value("\${ADMIN_EMAIL:admin@example.com}") }
                jsonPath("$.propertySources[1].source['management.endpoints.web.exposure.include']") {
                    value("health, info, refresh, busrefresh")
                }
            }
        }

        it("이커머스 서비스(product/order/payment/shipping)는 각자의 DB 기본 주소를 받는다") {
            mapOf("product" to 5434, "order" to 5435, "payment" to 5436, "shipping" to 5437).forEach { (name, port) ->
                mockMvc.get("/$name-service/default").andExpect {
                    status { isOk() }
                    jsonPath("$.propertySources[0].name") { value("classpath:/config-repo/$name-service.yml") }
                    jsonPath("$.propertySources[0].source['spring.datasource.url']") {
                        value("\${DB_URL:jdbc:postgresql://localhost:$port/$name}")
                    }
                }
            }
        }

        it("전용 설정 파일이 없는 서비스는 공통 설정만 받는다") {
            mockMvc.get("/unknown-service/default").andExpect {
                status { isOk() }
                jsonPath("$.propertySources[*].name", hasItem("classpath:/config-repo/application.yml"))
                jsonPath("$.propertySources", hasSize<Any>(1))
            }
        }
    }
})
