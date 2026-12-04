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

// 스프링 클라우드 의존성 버전 관리 BOM (2026.0.x = Spring Boot 4.2 대응)
dependencyManagement {
	imports {
		mavenBom("org.springframework.cloud:spring-cloud-dependencies:2026.0.0")
	}
}

dependencies {
	// Config Server: 설정 파일을 HTTP 로 다른 서비스에 제공
	implementation("org.springframework.cloud:spring-cloud-config-server")
	// 설정 변경 감지: /monitor 웹훅 + native 설정 폴더(file:) 변경 감시 → Bus 로 리프레시 이벤트 발행
	implementation("org.springframework.cloud:spring-cloud-config-monitor")
	// Spring Cloud Bus (Kafka): 리프레시 이벤트를 모든 서비스 인스턴스에 방송
	implementation("org.springframework.cloud:spring-cloud-starter-bus-kafka")
	// Config Server 도 Consul 에 등록 (책은 Eureka)
	implementation("org.springframework.cloud:spring-cloud-starter-consul-discovery")
	implementation("org.springframework.boot:spring-boot-starter-actuator")
	implementation("org.jetbrains.kotlin:kotlin-reflect")
	implementation("org.jetbrains.kotlin:kotlin-stdlib")

	testImplementation("org.springframework.boot:spring-boot-starter-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	testImplementation("io.kotest:kotest-runner-junit5:$kotestVersion")
	testImplementation("io.kotest:kotest-assertions-core:$kotestVersion")
	testImplementation("io.kotest:kotest-extensions-spring:$kotestVersion")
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
