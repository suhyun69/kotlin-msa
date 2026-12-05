package com.example.shipping

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/**
 * 테스트 시 PostgreSQL·Kafka 컨테이너를 띄우고 애플리케이션에 연결한다. (Docker 필요)
 * shipping 은 Kafka 토픽을 구독하므로, 기동 시 실제 브로커가 있어야 리스너가 동작한다.
 */
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    fun postgresContainer(): PostgreSQLContainer =
        PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))

    @Bean
    fun kafkaContainer(): KafkaContainer =
        KafkaContainer(DockerImageName.parse("apache/kafka:4.3.1")) // docker-compose 와 같은 이미지

    /**
     * 이벤트용 KafkaTemplate·리스너 팩토리는 KafkaProperties 로 직접 만들므로(@ServiceConnection 은 부트 기본 팩토리에만 적용)
     * spring.kafka.bootstrap-servers 자체를 컨테이너 주소로 덮어쓴다.
     */
    @Bean
    fun kafkaProperties(kafka: KafkaContainer) = DynamicPropertyRegistrar { registry ->
        registry.add("spring.kafka.bootstrap-servers") { kafka.bootstrapServers }
    }
}
