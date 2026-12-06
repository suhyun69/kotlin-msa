plugins {
	kotlin("jvm") version "2.4.21"
	kotlin("plugin.spring") version "2.4.21" // 스프링 클래스/함수를 'open'
	kotlin("plugin.jpa") version "2.4.21" // JPA @Entity를 위한 no-arg/all-open
	id("org.springframework.boot") version "4.2.0"
	id("io.spring.dependency-management") version "1.1.7"
}

group = "com.example"
version = "0.0.1-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(25)
	}
}

repositories {
	mavenCentral()
}

val kotestVersion = "6.2.7"

// Spring Cloud 버전 관리 (Boot 4.2 호환 릴리스 트레인)
dependencyManagement {
	imports {
		mavenBom("org.springframework.cloud:spring-cloud-dependencies:2026.0.0")
	}
}

dependencies {
	// Spring MVC, 내장 Tomcat, JSON(Jackson)
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	// JPA
	implementation("org.springframework.boot:spring-boot-starter-data-jpa")
	// 캐시 (13.02): Spring Cache 추상화(@Cacheable) + 구현체 Redis (Lettuce 클라이언트)
	implementation("org.springframework.boot:spring-boot-starter-cache")
	implementation("org.springframework.boot:spring-boot-starter-data-redis")
	// Consul 헬스 체크 대상(/actuator/health)
	implementation("org.springframework.boot:spring-boot-starter-actuator")
	// 분산 추적 (wikidocs 17.04): 요청마다 traceId·spanId 를 만들어 MDC(→ 로그 JSON)에 넣고, W3C traceparent 헤더로 다음 서비스에 넘긴다.
	// Micrometer Tracing + OpenTelemetry 브리지. 내보내기(Zipkin·OTLP)는 아직 없음 → 로그 상관관계만
	implementation("org.springframework.boot:spring-boot-micrometer-tracing-opentelemetry")
	implementation("io.micrometer:micrometer-tracing-bridge-otel")
	// 메트릭 (wikidocs 18.02): Micrometer 메트릭을 Prometheus 텍스트 형식으로 /actuator/prometheus 에 노출 (JVM·HTTP·Kafka·커스텀)
	implementation("io.micrometer:micrometer-registry-prometheus")
	// 서비스 디스커버리: 기동 시 Consul 에 자신을 등록
	implementation("org.springframework.cloud:spring-cloud-starter-consul-discovery")
	// Config Client: 기동 시 config-service 에서 설정을 받아온다
	implementation("org.springframework.cloud:spring-cloud-starter-config")
	// Spring Cloud Bus (Kafka): config-service 가 방송한 리프레시 이벤트를 받아 스스로 설정 갱신
	implementation("org.springframework.cloud:spring-cloud-starter-bus-kafka")
	// Spring Kafka: 주문 SAGA 이벤트 구독·발행 (10.05)
	implementation("org.springframework.boot:spring-boot-starter-kafka")
	// 코틀린 data class (역)직렬화용 Jackson 모듈 (Boot 4 = Jackson 3)
	implementation("tools.jackson.module:jackson-module-kotlin")
	implementation("org.jetbrains.kotlin:kotlin-reflect")
	implementation("org.jetbrains.kotlin:kotlin-stdlib")
	// Flyway 스키마 마이그레이션 (PostgreSQL)
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	implementation("org.flywaydb:flyway-database-postgresql")
	runtimeOnly("org.postgresql:postgresql")
	// OpenAPI 스펙(/v3/api-docs) 생성. UI는 게이트웨이의 Swagger UI에서 통합 제공
	implementation("org.springdoc:springdoc-openapi-starter-webmvc-api:3.2.1")
	testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
	// 테스트에서도 실제 Tracer 사용 (@AutoConfigureTracing. 기본은 테스트에서 추적 꺼짐)
	testImplementation("org.springframework.boot:spring-boot-micrometer-tracing-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	// 통합 테스트용 PostgreSQL 컨테이너
	testImplementation("org.springframework.boot:spring-boot-testcontainers")
	testImplementation("org.testcontainers:testcontainers-junit-jupiter")
	testImplementation("org.testcontainers:testcontainers-postgresql")
	testImplementation("org.testcontainers:testcontainers-kafka")
	testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
	// Kotest (JUnit5 플랫폼 위에서 동작) + Spring 연동
	testImplementation("io.kotest:kotest-runner-junit5:$kotestVersion")
	testImplementation("io.kotest:kotest-assertions-core:$kotestVersion")
	testImplementation("io.kotest:kotest-extensions-spring:$kotestVersion")
	// 코틀린 네이티브 Mocking 라이브러리
	testImplementation("io.mockk:mockk:1.14.13")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
	compilerOptions {
		freeCompilerArgs.addAll("-Xjsr305=strict", "-Xemit-jvm-type-annotations")
	}
}

tasks.withType<Test> {
	useJUnitPlatform()
}
