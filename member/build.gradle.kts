plugins {
	kotlin("jvm") version "2.4.21"
	kotlin("plugin.spring") version "2.4.21" // 스프링 클래스/함수를 'open'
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
	// Spring WebFlux, 내장 Netty, JSON(Jackson) - 12.03 에서 Spring MVC(Tomcat) 대신 논블로킹 스택으로
	implementation("org.springframework.boot:spring-boot-starter-webflux")
	// 코루틴 ↔ 리액터(WebFlux) 연결: suspend 컨트롤러를 Mono 로 바꿔 실행
	implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")
	// Spring Data R2DBC: 논블로킹 DB 접근 (12.04 에서 JPA 대신). CoroutineCrudRepository = suspend CRUD
	implementation("org.springframework.boot:spring-boot-starter-data-r2dbc")
	runtimeOnly("org.postgresql:r2dbc-postgresql")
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
	// 코틀린 data class (역)직렬화용 Jackson 모듈 (Boot 4 = Jackson 3)
	implementation("tools.jackson.module:jackson-module-kotlin")
	implementation("org.jetbrains.kotlin:kotlin-reflect")
	implementation("org.jetbrains.kotlin:kotlin-stdlib")
	// Flyway 스키마 마이그레이션 (PostgreSQL)
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	implementation("org.flywaydb:flyway-database-postgresql")
	runtimeOnly("org.postgresql:postgresql") // Flyway 전용 JDBC 드라이버 (Flyway 는 R2DBC 를 지원하지 않음)
	// 비밀번호 해시(BCrypt) - Spring Security 전체가 아닌 crypto 모듈만 사용
	implementation("org.springframework.security:spring-security-crypto")
	// JWT 발급 (게이트웨이와 같은 비밀 키 사용)
	implementation("io.jsonwebtoken:jjwt-api:0.13.0")
	runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
	runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.13.0")
	// OpenAPI 스펙(/v3/api-docs) 생성. UI는 게이트웨이의 Swagger UI에서 통합 제공
	implementation("org.springdoc:springdoc-openapi-starter-webflux-api:3.2.1")
	testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
	// 테스트에서도 실제 Tracer 사용 (@AutoConfigureTracing. 기본은 테스트에서 추적 꺼짐)
	testImplementation("org.springframework.boot:spring-boot-micrometer-tracing-test")
	// WebTestClient (MockMvc 대신)
	testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
	// 통합 테스트용 PostgreSQL 컨테이너
	testImplementation("org.springframework.boot:spring-boot-testcontainers")
	testImplementation("org.testcontainers:testcontainers-junit-jupiter")
	testImplementation("org.testcontainers:testcontainers-postgresql")
	// @ServiceConnection 이 PostgreSQL 컨테이너로 R2DBC 접속 정보(R2dbcConnectionDetails)도 만들 때 필요 (12.04)
	testImplementation("org.testcontainers:testcontainers-r2dbc")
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
