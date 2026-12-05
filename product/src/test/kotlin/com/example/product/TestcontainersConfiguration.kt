package com.example.product

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/** 테스트 시 PostgreSQL·Kafka 컨테이너를 띄우고 애플리케이션에 연결한다. (Docker 필요) */
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    fun postgresContainer(): PostgreSQLContainer =
        PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))

    @Bean
    fun kafkaContainer(): KafkaContainer =
        KafkaContainer(DockerImageName.parse("apache/kafka:4.3.1")) // docker-compose 와 같은 이미지

    /** 리스너 팩토리·DLT 템플릿을 KafkaProperties 로 만드므로 spring.kafka.bootstrap-servers 를 컨테이너 주소로 덮어쓴다 */
    @Bean
    fun kafkaProperties(kafka: KafkaContainer) = DynamicPropertyRegistrar { registry ->
        registry.add("spring.kafka.bootstrap-servers") { kafka.bootstrapServers }
    }
}
