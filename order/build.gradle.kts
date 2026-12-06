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

// MockWebServer3(테스트)는 OkHttp 5 필요 → Boot 관리 버전(4.x) 덮어쓰기
extra["okhttp.version"] = "5.5.1"

dependencies {
	// Spring MVC, 내장 Tomcat, JSON(Jackson)
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	// JPA
	implementation("org.springframework.boot:spring-boot-starter-data-jpa")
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
	// Spring Kafka: KafkaTemplate 으로 주문 이벤트 발행 (wikidocs 08.04, 07.04 의 Stream/StreamBridge 대체)
	// Bus 는 여전히 내부적으로 Stream Kafka 바인더를 쓰지만, 비즈니스 이벤트는 Kafka 를 직접 다룬다
	implementation("org.springframework.boot:spring-boot-starter-kafka")
	// WebClient: 논블로킹 HTTP 클라이언트로 product-service 호출 (12.05 에서 OpenFeign 대신). 웹 서버는 여전히 Spring MVC(Tomcat)
	implementation("org.springframework.boot:spring-boot-starter-webclient")
	// @LoadBalanced WebClient → http://product-service 를 Consul 에서 찾은 인스턴스로 로드밸런싱
	implementation("org.springframework.cloud:spring-cloud-starter-loadbalancer")
	// 서킷 브레이커·재시도·타임 리미터: Resilience4j (설정 resilience4j.* → 레지스트리 빈, /actuator/circuitbreakers)
	implementation("org.springframework.cloud:spring-cloud-starter-circuitbreaker-resilience4j")
	// Resilience4j 를 suspend 함수에 거는 코루틴 확장 (executeSuspendFunction)
	implementation("io.github.resilience4j:resilience4j-kotlin")
	// 코틀린 data class (역)직렬화용 Jackson 모듈 (Boot 4 = Jackson 3)
	implementation("tools.jackson.module:jackson-module-kotlin")
	implementation("org.jetbrains.kotlin:kotlin-reflect")
	// 코루틴: 요청과 무관한 백그라운드 작업(감사 로그)을 스레드를 막지 않고 실행 (12.03)
	implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core")
	// suspend 컨트롤러(Spring MVC 도 지원), WebClient 의 awaitBody 등 Reactor ↔ 코루틴 연결 (12.05)
	implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")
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
	// 통합 테스트용 Kafka 컨테이너 (이벤트 발행 검증)
	testImplementation("org.testcontainers:testcontainers-kafka")
	// product-service 자리에 둘 가짜 HTTP 서버 (WebClient 호출 검증)
	testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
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
