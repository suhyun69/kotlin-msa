package com.example.order

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/**
 * 테스트 시 PostgreSQL 컨테이너를 띄우고 DataSource에 자동 연결한다. (Docker 필요)
 * 또 Feign 이 호출할 product-service 로 가짜 서버(FakeProductService)를 등록한다.
 */
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    fun postgresContainer(): PostgreSQLContainer =
        PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))

    /** Consul 대신 SimpleDiscoveryClient 에 인스턴스 등록 → @FeignClient(name = "product-service") 가 가짜 서버를 호출 */
    @Bean
    fun productServiceInstance() = DynamicPropertyRegistrar { registry ->
        registry.add("spring.cloud.discovery.client.simple.instances.product-service[0].uri") { FakeProductService.baseUrl }
    }
}
