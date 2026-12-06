plugins {
	kotlin("jvm") version "2.4.21"
	kotlin("plugin.spring") version "2.4.21"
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
// MockWebServer3(테스트)는 OkHttp 5 필요 → Boot 관리 버전(4.x) 덮어쓰기
extra["okhttp.version"] = "5.5.1"

// 스프링 클라우드 의존성 버전 관리 BOM (2026.0.x = Spring Boot 4.2 대응)
dependencyManagement {
	imports {
		mavenBom("org.springframework.cloud:spring-cloud-dependencies:2026.0.0")
	}
}

dependencies {
	// Spring Cloud Gateway (WebFlux + Netty 기반, 논블로킹)
	// 주의: spring-boot-starter-webmvc(Tomcat)와 함께 추가하면 안 된다.
	implementation("org.springframework.cloud:spring-cloud-starter-gateway-server-webflux")
	// 서비스 디스커버리: Consul 에서 member-service 주소를 조회 (lb:// 라우팅, LoadBalancer 포함)
	implementation("org.springframework.cloud:spring-cloud-starter-consul-discovery")
	// Config Client: 기동 시 config-service 에서 설정을 받아온다
	implementation("org.springframework.cloud:spring-cloud-starter-config")
	// Spring Cloud Bus (Kafka): config-service 가 방송한 리프레시 이벤트를 받아 스스로 설정 갱신
	implementation("org.springframework.cloud:spring-cloud-starter-bus-kafka")
	implementation("org.springframework.boot:spring-boot-starter-actuator")
	// 분산 추적 (wikidocs 17.04): 요청마다 traceId·spanId 를 만들어 MDC(→ 로그 JSON)에 넣고, W3C traceparent 헤더로 다음 서비스에 넘긴다.
	// Micrometer Tracing + OpenTelemetry 브리지. 내보내기(Zipkin·OTLP)는 아직 없음 → 로그 상관관계만
	implementation("org.springframework.boot:spring-boot-micrometer-tracing-opentelemetry")
	implementation("io.micrometer:micrometer-tracing-bridge-otel")
	// 메트릭 (wikidocs 18.02): Micrometer 메트릭을 Prometheus 텍스트 형식으로 /actuator/prometheus 에 노출 (JVM·HTTP·Kafka·커스텀)
	implementation("io.micrometer:micrometer-registry-prometheus")
	// Swagger UI: 각 서비스의 OpenAPI 문서를 게이트웨이에서 통합 제공
	implementation("org.springdoc:springdoc-openapi-starter-webflux-ui:3.2.1")
	// 코루틴과 Reactor 연동 (향후 사용)
	implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")
	implementation("org.jetbrains.kotlin:kotlin-reflect")
	implementation("org.jetbrains.kotlin:kotlin-stdlib")
	// JWT 검증 (04.03)
	implementation("io.jsonwebtoken:jjwt-api:0.13.0")
	runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
	runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.13.0")

	testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
	// 테스트에서도 실제 Tracer 사용 (@AutoConfigureTracing. 기본은 테스트에서 추적 꺼짐)
	testImplementation("org.springframework.boot:spring-boot-micrometer-tracing-test")
	testImplementation("io.kotest:kotest-runner-junit5:$kotestVersion")
	testImplementation("io.kotest:kotest-assertions-core:$kotestVersion")
	testImplementation("io.kotest:kotest-extensions-spring:$kotestVersion")
	testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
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
