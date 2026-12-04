# kotlin-msa

코틀린 + 스프링 부트로 이커머스 MSA를 단계적으로 구축하는 학습용 프로젝트입니다.
위키독스 『[속성 스프링 클라우드와 서비스 메시](https://wikidocs.net/298420)』의 흐름을 따라가며,
책의 예제를 최신 버전(Spring Boot 4 / Kotlin 2.4 / Java 25)에 맞춰 구현합니다.

## 서비스 구성

| 서비스 | 경로 | 설명 | 상태 |
|---|---|---|---|
| gateway | [`gateway/`](gateway) | API 게이트웨이 (Spring Cloud Gateway) | 04장 02절 (라우팅 + 필터) |
| member | [`member/`](member) | 회원 API | 03장 03절 (Kotest 단위/통합 테스트) |

```
클라이언트 ──▶ gateway :8080 ──(/api/v1/members/**)──▶ member :8081 ──▶ member-db :5433
```

클라이언트는 게이트웨이(8080)만 호출하며, 내부 서비스 주소를 알 필요가 없습니다.

## 기술 스택

- Kotlin 2.4.21, Java 25
- Spring Boot 4.2.0 (Spring MVC, Spring Data JPA, Actuator)
- Spring Cloud 2026.0.0 (Spring Cloud Gateway — WebFlux/Netty)
- PostgreSQL 17, Flyway
- Gradle 9.9 (Kotlin DSL)
- Docker Compose
- API 문서: springdoc-openapi 3 (Swagger UI)
- 테스트: Kotest 6, MockK, Testcontainers

## 프로젝트 구조

```
kotlin-msa/
├── docker-compose.yml   # member-db(PostgreSQL) + member + gateway
├── Makefile             # make up / down / clean ...
├── gateway/             # API 게이트웨이 (독립 Gradle 프로젝트)
│   ├── Dockerfile
│   └── src/
└── member/              # 회원 서비스 (독립 Gradle 프로젝트)
    ├── Dockerfile
    └── src/
```

- 각 서비스는 자체 Gradle Wrapper를 가진 독립 프로젝트이며, 서비스 디렉터리에서 `./gradlew`로 빌드합니다.
- `Dockerfile`은 서비스 공통으로 multi-stage 빌드(JDK 25에서 `bootJar` → JRE 25 이미지)를 사용합니다.

## 진행 현황

| 장·절 | 내용 | 반영 |
|---|---|---|
| [03.01](https://wikidocs.net/298420) | 코틀린 + Spring MVC RESTful API 골격 | member |
| [03.02](https://wikidocs.net/298422) | JPA `@Entity` 설계, 회원 도메인 구현 | member (+ PostgreSQL, Flyway, Docker Compose) |
| [03.03](https://wikidocs.net/298424) | Kotest 단위/통합 테스트 | member |
| [04.01](https://wikidocs.net/298434) | Spring Cloud Gateway 구축, 라우팅 | gateway |
| [04.02](https://wikidocs.net/298431) | 글로벌 필터, 라우트별 게이트웨이 필터 | gateway |

> 인증/인가(04.03~)는 아직 반영하지 않았습니다.

## 빠른 시작

Docker와 `make`가 필요합니다.

```bash
make up
```

한 번에 다음을 수행합니다.

1. PostgreSQL 컨테이너 구동 (헬스 체크 통과까지 대기)
2. member 이미지 빌드 및 기동 → 기동 시 Flyway가 스키마 초기화
3. gateway 이미지 빌드 및 기동
4. member, gateway의 `/actuator/health`가 `UP`이 될 때까지 대기

| 명령 | 설명 |
|---|---|
| `make up` | DB + 스키마 초기화 + member + gateway 기동 |
| `make down` | 중지 (DB 데이터 유지) |
| `make clean` | 중지 + DB 볼륨 삭제 |
| `make logs` | 전체 로그 보기 (`make logs s=gateway`처럼 서비스 지정 가능) |
| `make ps` | 컨테이너 상태 |
| `make db` | psql 접속 |

호스트 포트 기본값과 변경용 환경변수:

| 서비스 | 기본 포트 | 환경변수 |
|---|---|---|
| gateway | `8080` | `GATEWAY_PORT` |
| member | `8081` | `MEMBER_PORT` |
| member-db | `5433` | `MEMBER_DB_PORT` |

```bash
GATEWAY_PORT=9000 make up
```

## 책과 다른 점

책의 예제를 최신 버전에 맞추면서 달라진 부분입니다.

| 항목 | 책 | 이 프로젝트 | 이유 |
|---|---|---|---|
| 버전 | Boot 3.2.5 / Kotlin 1.9.24 / Cloud 2023.0.1 | Boot 4.2.0 / Kotlin 2.4.21 / Cloud 2026.0.0 / Java 25 | 지원 종료, JDK 25 호환 |
| 패키지 | `com.ecommerce.*` | `com.example.*` | 프로젝트 생성 시 지정 |
| Jackson | `com.fasterxml.jackson.module:jackson-module-kotlin` | `tools.jackson.module:jackson-module-kotlin` | Boot 4는 Jackson 3 |
| DB | H2 인메모리 | PostgreSQL + Flyway (`ddl-auto: validate`) | 운영과 같은 DB, 스키마 이력 관리 |
| `BaseEntity` setter | `private set` | `protected set` | Kotlin 2.x + JPA all-open 플러그인에서 `private set` 컴파일 불가 |
| 예외 응답 | 처리 없음 (500) | 중복 이메일 409, 없는 회원 404 | `GlobalExceptionHandler` 추가 |
| 통합 테스트 DB | H2 + `application-test.yml` | Testcontainers PostgreSQL | 운영과 같은 DB로 검증 |
| 테스트 `@Transactional` 롤백 | 사용 | `beforeEach { deleteAll() }` | Kotest에서는 테스트별 롤백이 적용되지 않음 |
| Gateway 스타터 | `spring-cloud-starter-gateway` | `spring-cloud-starter-gateway-server-webflux` | 최신 Spring Cloud에서 이름 변경 |
| Gateway 설정 키 | `spring.cloud.gateway.routes` | `spring.cloud.gateway.server.webflux.routes` | 최신 Spring Cloud에서 변경 |
| 글로벌 필터 latency | 측정 로직 생략 | 요청 시작 시각으로 실제 측정, 가장 먼저 실행(`HIGHEST_PRECEDENCE`) | 전체 처리 시간을 로그로 확인 |
| 미래 서비스 라우트 | product/order 라우트 미리 등록 | 서비스 생성 시 추가 | 없는 서비스로 라우팅하면 오류만 발생 |
| 호스트 포트 | DB 5432 | DB 5433 | 로컬 다른 프로젝트와 충돌 회피 |

## API 문서 (Swagger UI)

`make up` 후 게이트웨이의 Swagger UI에서 모든 서비스의 API 문서를 볼 수 있습니다.

- Swagger UI: http://localhost:8080/swagger-ui.html (상단 "Select a definition"에서 서비스 선택)
- 각 서비스는 `springdoc-openapi-starter-webmvc-api`로 `/v3/api-docs`(스펙 JSON)만 제공하고, UI는 게이트웨이(`springdoc-openapi-starter-webflux-ui`)가 통합 제공합니다.
- 게이트웨이는 `/{서비스}/v3/api-docs` 경로를 각 서비스의 `/v3/api-docs`로 라우팅합니다. (예: `/member/v3/api-docs`)
- 서비스 스펙의 서버 주소를 상대 경로(`/`)로 두어, "Try it out" 요청도 게이트웨이를 거쳐 전달됩니다.
- 새 서비스를 추가할 때: 서비스에 springdoc 의존성 추가 → 게이트웨이에 문서 라우트 + `springdoc.swagger-ui.urls` 항목 추가

## gateway 서비스

Spring Cloud Gateway(WebFlux/Netty 기반, 논블로킹)로 경로별 라우팅을 수행합니다. `spring-boot-starter-webmvc`(Tomcat)와 함께 쓰면 충돌하므로 넣지 않습니다.

```
gateway/src/main/kotlin/com/example/gateway
├── GatewayApplication.kt
└── filter/
    └── GlobalLoggingFilter.kt               # 글로벌 필터 (모든 라우트)
gateway/src/main/resources/application.yml   # 라우팅 규칙 + 라우트별 필터
```

라우트는 **Predicate(IF: 어떤 요청을)** + **Filter(THEN: 어떤 사전/사후 작업을)** 로 구성됩니다.

### 라우팅 규칙 (`gateway/src/main/resources/application.yml`)

| 라우트 ID | 경로 | 대상 |
|---|---|---|
| `member-service-route` | `/api/v1/members/**` | `${MEMBER_SERVICE_URI}` (기본 `http://localhost:8081`, compose에서는 `http://member:8080`) |
| `member-api-docs-route` | `/member/v3/api-docs` | member의 `/v3/api-docs` (`RewritePath`) |

### 필터

| 종류 | 적용 범위 | 구현 | 동작 |
|---|---|---|---|
| 글로벌 필터 | 모든 라우트 | `GlobalLoggingFilter` (`@Component`) | 요청 ID·메서드·경로와 응답 상태·처리 시간(ms) 로깅 |
| 게이트웨이 필터 | `member-service-route` | `AddRequestHeader` (정식 표기) | member로 가는 요청에 `X-Request-Source: gateway-service` 추가 |
| 게이트웨이 필터 | `member-service-route` | `AddResponseHeader=...` (축약 표기) | 클라이언트 응답에 `X-Response-Source: gateway-service` 추가 |

```bash
curl -i http://localhost:8080/api/v1/members/1   # 응답 헤더에 X-Response-Source 확인
make logs s=gateway                              # [Global Filter] 로그 확인
```

### 참고

- 지금은 대상 주소를 고정해 두고, 05장에서 서비스 디스커버리(`lb://MEMBER-SERVICE`)로 바꿉니다.
- 다른 서비스 라우트는 해당 서비스를 만들 때 추가합니다.
- 최신 Spring Cloud Gateway에서는 라우트 설정 키가 `spring.cloud.gateway.server.webflux.routes`입니다. (책의 `spring.cloud.gateway.routes`에서 변경됨)

### 로컬 실행 / 테스트

```bash
cd gateway
./gradlew bootRun   # member가 localhost:8081에 떠 있어야 함
./gradlew test      # MockWebServer로 member를 대체해 라우팅 검증
```

- 테스트(`GatewayRoutingTest`)는 Kotest `DescribeSpec` + `WebTestClient`로, 경로가 맞는 요청이 member로 그대로 전달되는지, 필터가 요청/응답 헤더를 추가하는지, 라우트가 없는 경로가 404인지 검증합니다.
- MockWebServer 3는 OkHttp 5가 필요해, `build.gradle.kts`에서 Boot가 관리하는 OkHttp 버전(4.x)을 덮어씁니다.

## member 서비스

### 패키지 구조

```
member/src/main/kotlin/com/example/member
├── MemberApplication.kt   # @EnableJpaAuditing
├── api/                   # Controller, DTO(+변환 확장 함수), 예외 처리
├── service/               # 비즈니스 로직
└── domain/                # BaseEntity, Member 엔티티, MemberRepository
member/src/main/resources/db/migration   # Flyway 마이그레이션 SQL
```

### 로컬 실행 (IDE / Gradle)

DB만 컨테이너로 띄우고 애플리케이션은 로컬에서 실행할 수 있습니다.

```bash
docker compose up -d member-db
cd member
DB_URL=jdbc:postgresql://localhost:5433/member ./gradlew bootRun
```

DB 접속 정보는 환경변수 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`로 설정합니다. 스키마는 Flyway가 관리하며, Hibernate는 `validate`만 수행합니다.

### DB 마이그레이션 (Flyway)

- 마이그레이션 SQL은 서비스가 소유합니다: `member/src/main/resources/db/migration`
- 애플리케이션 기동 시 Flyway가 미적용 버전을 순서대로 적용하고, 이력은 `flyway_schema_history` 테이블에 남습니다.
- 스키마 변경은 기존 파일을 수정하지 말고 새 버전 파일을 추가합니다. (예: `V2__add_member_grade.sql`)
- 이미 적용된 파일을 수정하면 체크섬 불일치로 기동이 실패합니다. 로컬에서 처음부터 다시 만들려면 `make clean && make up`.

### 테스트

Kotest(JUnit5 플랫폼)로 작성하며, Docker가 실행 중이어야 합니다. (통합 테스트가 Testcontainers로 PostgreSQL을 띄움)

```bash
cd member
./gradlew test
```

| 종류 | 클래스 | 스타일 | 방식 |
|---|---|---|---|
| 단위 | `service/MemberServiceTest` | `BehaviorSpec` (Given/When/Then) | MockK로 `MemberRepository` 대체 |
| 통합 | `api/MemberControllerTest` | `DescribeSpec` (describe/context/it) | `@SpringBootTest` + MockMvc + PostgreSQL 컨테이너 |

- Kotest 전역 설정은 `src/test/kotlin/io/kotest/provided/ProjectConfig.kt`에 있으며, `SpringExtension`이 스펙 생성자에 스프링 빈을 주입합니다.
- Kotlin 확장 함수(`findByIdOrNull` 등)는 MockK로 직접 모킹할 수 없으므로, 내부에서 호출되는 `findById`를 모킹합니다.

### API

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/v1/members/join` | 회원 가입 (이메일 중복 시 409) |
| GET | `/api/v1/members/{memberId}` | 회원 조회 (없으면 404) |
| GET | `/actuator/health` | 헬스 체크 |
| GET | `/v3/api-docs` | OpenAPI 스펙 (JSON) |

게이트웨이(8080)를 통해 호출합니다. (member 8081로 직접 호출도 가능)

```bash
curl -X POST http://localhost:8080/api/v1/members/join \
  -H 'Content-Type: application/json' \
  -d '{"email":"hong@example.com","name":"홍길동","address":"서울"}'

curl http://localhost:8080/api/v1/members/1
```
