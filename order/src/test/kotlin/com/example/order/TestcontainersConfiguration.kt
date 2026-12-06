package com.example.order

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Network
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.time.Duration

/**
 * 테스트 시 PostgreSQL·Kafka·Debezium Connect 컨테이너를 한 네트워크에 띄우고 애플리케이션에 연결한다. (Docker 필요)
 * 이벤트는 운영과 똑같이 outbox → Debezium → Kafka 로 나간다 (11.04).
 * 또 WebClient 가 호출할 product-service 로 가짜 서버(FakeProductService)를 등록한다.
 */
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    // 테스트 컨텍스트(설정 조합)마다 따로: 같은 네트워크에 kafka·db 별칭이 둘이면 Debezium 이 다른 컨텍스트의 DB·Kafka 에 붙는다
    private val network: Network = Network.newNetwork()

    @Bean
    @ServiceConnection
    fun postgresContainer(): PostgreSQLContainer =
        PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))
            .withNetwork(network)
            .withNetworkAliases(DebeziumOutboxConnector.DB_ALIAS)
            // Debezium 이 WAL 에서 변경을 읽으려면 logical 이어야 한다 (docker-compose 와 같음)
            .withCommand("postgres", "-c", "fsync=off", "-c", "wal_level=logical")

    @Bean
    fun kafkaContainer(): KafkaContainer =
        KafkaContainer(DockerImageName.parse("apache/kafka:4.3.1")) // docker-compose 와 같은 이미지
            .withNetwork(network)
            .withListener("kafka:19092") // 같은 네트워크의 Debezium Connect 가 접속할 주소

    /** outbox → Kafka 를 옮기는 Debezium (Kafka Connect). docker-compose 의 connect 와 같은 이미지 */
    @Bean
    fun debeziumConnect(kafka: KafkaContainer): GenericContainer<*> =
        GenericContainer(DockerImageName.parse("quay.io/debezium/connect:3.7.1.Final"))
            .withNetwork(network)
            .withEnv("BOOTSTRAP_SERVERS", "kafka:19092")
            .withEnv("GROUP_ID", "debezium-connect")
            .withEnv("CONFIG_STORAGE_TOPIC", "debezium_connect_configs")
            .withEnv("OFFSET_STORAGE_TOPIC", "debezium_connect_offsets")
            .withEnv("STATUS_STORAGE_TOPIC", "debezium_connect_statuses")
            .withEnv("HEAP_OPTS", "-Xms128m -Xmx512m") // 기본(최대 2G)이면 테스트 컨텍스트가 여럿일 때 Docker 메모리 부족
            .withExposedPorts(8083)
            .waitingFor(Wait.forHttp("/connectors").forPort(8083).withStartupTimeout(Duration.ofMinutes(2)))
            .dependsOn(kafka)

    /** Flyway 가 outbox 테이블을 만든 뒤 저장소의 커넥터 설정을 등록한다 */
    @Bean
    fun debeziumOutboxConnector(debeziumConnect: GenericContainer<*>, postgresContainer: PostgreSQLContainer) =
        DebeziumOutboxConnector(debeziumConnect, postgresContainer)

    /** 리스너 팩토리·DLT 템플릿을 KafkaProperties 로 만드므로 spring.kafka.bootstrap-servers 를 컨테이너 주소로 덮어쓴다 */
    @Bean
    fun kafkaProperties(kafka: KafkaContainer) = DynamicPropertyRegistrar { registry ->
        registry.add("spring.kafka.bootstrap-servers") { kafka.bootstrapServers }
    }

    /** Consul 대신 SimpleDiscoveryClient 에 인스턴스 등록 → @LoadBalanced WebClient 의 http://product-service 가 가짜 서버를 호출 */
    @Bean
    fun productServiceInstance() = DynamicPropertyRegistrar { registry ->
        registry.add("spring.cloud.discovery.client.simple.instances.product-service[0].uri") { FakeProductService.baseUrl }
    }
}
