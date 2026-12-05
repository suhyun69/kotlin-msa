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
 * shipping 은 Kafka 토픽을 구독하므로, 기동 시 실제 브로커가 있어야 바인딩이 만들어진다.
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

    /** Stream Kafka 바인더는 spring.kafka.* 가 아닌 자체 속성(config-repo 의 binder.brokers)을 쓰므로 직접 덮어쓴다. */
    @Bean
    fun kafkaProperties(kafka: KafkaContainer) = DynamicPropertyRegistrar { registry ->
        registry.add("spring.cloud.stream.kafka.binder.brokers") { kafka.bootstrapServers }
    }
}
