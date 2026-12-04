# kotlin-msa

코틀린 + 스프링 부트로 이커머스 MSA를 단계적으로 구축하는 학습용 프로젝트입니다.
위키독스 『[속성 스프링 클라우드와 서비스 메시](https://wikidocs.net/298420)』의 흐름을 따라가며,
책의 예제를 최신 버전(Spring Boot 4 / Kotlin 2.4 / Java 25)에 맞춰 구현합니다.

## 서비스 구성

| 서비스 | 경로 | 설명 | 상태 |
|---|---|---|---|
| gateway | [`gateway/`](gateway) | API 게이트웨이 (Spring Cloud Gateway) | 05장 05절 (JWT 인증·인가, 타임아웃·재시도, Consul 디스커버리, 중앙 설정·동적 리프레시, 프로파일) |
| member | [`member/`](member) | 회원 API | 05장 05절 (역할, 관리자 API, Consul 등록, 중앙 설정·동적 리프레시, 프로파일) |
| config-service | [`config-service/`](config-service) | 중앙 설정 서버 (Spring Cloud Config Server, native) + 설정 변경 감지·Bus 방송, 프로파일별 설정 | 05장 05절 |
| consul | `docker-compose.yml` | 서비스 디스커버리 (HashiCorp Consul) | 05장 02절 |
| kafka | `docker-compose.yml` | 메시지 브로커 (Spring Cloud Bus 전파용, KRaft 단일 노드) | 05장 04절 |

```
                    config-service :8888 ── ⓪ 기동 시 설정 제공 ──┬───────────────────┐
                                                                 ▼                   ▼
                         ┌──────────── consul :8500 ◀──────────────┐                 │
                         │ ② lb://member-service 조회     ① 기동 시 등록 + 헬스 체크  │
                         ▼                                         │                 │
클라이언트 ──▶ gateway :8080 ──(/api/v1/members/**, /api/v1/admin/members/**)──▶ member :8081 ──▶ member-db :5433

설정 변경 시: config-repo 파일 수정 ─▶ config-service(파일 감시) ─▶ kafka :9094 (springCloudBus 토픽) ─▶ member·gateway 자동 리프레시
```

클라이언트는 게이트웨이(8080)만 호출하며, 내부 서비스 주소를 알 필요가 없습니다.
게이트웨이도 member 주소를 고정해 두지 않고, Consul에서 서비스 이름(`member-service`)으로 조회합니다.
member·gateway의 설정(DB, JWT, 라우팅 등)은 각 서비스가 아닌 config-service에서 한곳에 관리합니다.

## 인증·인가 흐름 (JWT + RBAC)

```
1) 로그인     클라이언트 ── POST /login ──▶ gateway (공개 경로, 통과) ──▶ member: 이메일/비밀번호 검증
               → JWT 발급 { sub: 회원 ID, roles: ["USER"] 또는 ["ADMIN","USER"] }
2) API 호출   클라이언트 ── Authorization: Bearer {JWT} ──▶ gateway
3) 인증       gateway: 서명·만료 검증 ── 실패 ──▶ 401 Unauthorized
4) 인가       gateway: 경로에 필요한 역할이 roles 에 있는지 ── 없음 ──▶ 403 Forbidden
5) 전달       X-Member-Id: {회원 ID} 헤더 추가 ──▶ 내부 서비스 (JWT를 몰라도 됨)
```

- 인증(누구인가?)과 역할 단위의 포괄적 인가(무엇을 할 수 있는가?)는 게이트웨이에서 중앙 처리하는 **횡단 관심사**입니다. 내부 서비스는 `X-Member-Id` 헤더만 신뢰하고, "이 주문이 이 회원의 것인가" 같은 세분화된 권한만 직접 검사합니다.
- 토큰은 HMAC-SHA(대칭키)로 서명하며, member(발급)와 gateway(검증)가 같은 비밀 키를 사용합니다. 비밀 키(`jwt.secret`)는 config-service의 공통 설정(`config-repo/application.yml`)에 한 번만 정의합니다.
- 공개 경로와 경로별 필요 역할은 [`config-service/src/main/resources/config-repo/gateway-service.yml`](config-service/src/main/resources/config-repo/gateway-service.yml)의 `security.*`에서 설정합니다.

| 설정 | 경로 | 조건 |
|---|---|---|
| `security.public-paths` | `/api/v1/members/join`, `/api/v1/members/login`, `/*/v3/api-docs` | 토큰 불필요 |
| `security.required-roles` | `/api/v1/admin/**` | `ADMIN` |
| `security.required-roles` | `/api/v1/orders/**` | `USER` (order 서비스 추가 대비) |
| (그 외) | | 유효한 토큰만 있으면 통과 |

- 역할: 가입하면 항상 `USER`입니다. `ADMIN`은 member 기동 시 `admin.email`/`admin.password` 설정으로만 생성되며, dev 프로파일 기본값은 `admin@example.com` / `admin1234`(로컬 개발용)입니다. prod는 `ADMIN_EMAIL`/`ADMIN_PASSWORD` 환경변수를 줄 때만 생성합니다.
- 클라이언트가 직접 보낸 `X-Member-Id` 헤더는 게이트웨이가 항상 제거합니다. (위장 방지)

```bash
# 가입 → 로그인 → 토큰으로 내 정보 조회
curl -X POST http://localhost:8080/api/v1/members/join -H 'Content-Type: application/json' \
  -d '{"email":"hong@example.com","name":"홍길동","address":"서울","password":"password123"}'

TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/members/login -H 'Content-Type: application/json' \
  -d '{"email":"hong@example.com","password":"password123"}' | jq -r .accessToken)

curl http://localhost:8080/api/v1/members/me -H "Authorization: Bearer $TOKEN"     # 200
curl http://localhost:8080/api/v1/members/me                                       # 401
curl http://localhost:8080/api/v1/admin/members -H "Authorization: Bearer $TOKEN"  # 403 (USER)

# 관리자로 로그인 → 전체 회원 목록
ADMIN_TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/members/login -H 'Content-Type: application/json' \
  -d '{"email":"admin@example.com","password":"admin1234"}' | jq -r .accessToken)
curl http://localhost:8080/api/v1/admin/members -H "Authorization: Bearer $ADMIN_TOKEN"  # 200
```

> 주의: member의 호스트 포트(8081)는 디버깅용으로 열려 있어 게이트웨이를 우회할 수 있습니다. 운영에서는 내부 서비스 포트를 외부에 노출하지 않습니다.

## 기술 스택

- Kotlin 2.4.21, Java 25
- Spring Boot 4.2.0 (Spring MVC, Spring Data JPA, Actuator)
- Spring Cloud 2026.0.0 (Spring Cloud Gateway — WebFlux/Netty, Spring Cloud Consul Discovery, LoadBalancer, Spring Cloud Config)
- HashiCorp Consul 2.1 (서비스 디스커버리)
- Spring Cloud Bus + Apache Kafka 4.3 (설정 변경 전파)
- PostgreSQL 17, Flyway
- Gradle 9.9 (Kotlin DSL)
- Docker Compose
- API 문서: springdoc-openapi 3 (Swagger UI)
- 인증: JWT (jjwt 0.13), BCrypt (`spring-security-crypto`)
- 테스트: Kotest 6, MockK, Testcontainers, MockWebServer

## 프로젝트 구조

```
kotlin-msa/
├── docker-compose.yml   # consul + kafka + config-service + member-db(PostgreSQL) + member + gateway
├── Makefile             # make up / down / clean ...
├── config-service/      # 중앙 설정 서버 (독립 Gradle 프로젝트)
│   ├── Dockerfile
│   └── src/main/resources/config-repo/   # 각 서비스 설정 파일 (책의 config Git 저장소 역할)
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
| [04.03](https://wikidocs.net/298433) | JWT 기반 인증, 회원 서비스와 게이트웨이 연동 | gateway, member |
| [04.04](https://wikidocs.net/298432) | 역할 기반 인가(RBAC), 게이트웨이 1차 권한 검증 | gateway, member |
| [04.05](https://wikidocs.net/298435) | 게이트웨이 안정성: 타임아웃, 재시도(Retry) | gateway |
| 05.01 | Netflix Eureka 서비스 등록·조회 | 건너뜀 (05.02의 Consul로 바로 구성) |
| [05.02](https://wikidocs.net/298438) | HashiCorp Consul 서비스 디스커버리 | gateway, member, consul |
| [05.03](https://wikidocs.net/298436) | Spring Cloud Config Server 중앙 설정 관리 | config-service, gateway, member |
| [05.04](https://wikidocs.net/298437) | 설정 형상 관리, 동적 리프레시(`/actuator/refresh`), Spring Cloud Bus(Kafka) 전파 | config-service, gateway, member, kafka |
| [05.05](https://wikidocs.net/298440) | 환경 분리(dev, prod): 프로파일별 설정 파일 | config-service, gateway, member |

## 빠른 시작

Docker와 `make`가 필요합니다.

```bash
make up
```

한 번에 다음을 수행합니다.

1. Consul, Kafka, PostgreSQL 컨테이너 구동 (헬스 체크 통과까지 대기)
2. config-service 이미지 빌드 및 기동 → Consul에 `config-service`로 등록, 설정 폴더 감시 시작
3. member 이미지 빌드 및 기동 → config-service에서 설정을 받아오고, Flyway가 스키마 초기화, Consul에 `member-service`로 등록
4. gateway 이미지 빌드 및 기동 → config-service에서 설정을 받아오고, Consul에 `gateway-service`로 등록
5. config-service, member, gateway의 `/actuator/health`가 `UP`이 될 때까지 대기
6. Consul의 member 헬스 체크가 `passing`이 될 때까지 대기 (게이트웨이는 passing 인스턴스로만 라우팅)

| 명령 | 설명 |
|---|---|
| `make up` | Consul + config-service + DB + 스키마 초기화 + member + gateway 기동 |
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
| consul (UI·API) | `8500` | `CONSUL_PORT` |
| config-service | `8888` | `CONFIG_PORT` |
| kafka (호스트용 리스너) | `9094` | `KAFKA_PORT` |

```bash
GATEWAY_PORT=9000 make up
```

설정 프로파일은 기본 `dev`이며, `SPRING_PROFILES_ACTIVE`로 바꿀 수 있습니다. prod는 비밀 키를 반드시 환경변수로 줘야 합니다. (아래 [프로파일별 설정](#프로파일별-설정-dev--prod) 참고)

```bash
SPRING_PROFILES_ACTIVE=prod JWT_SECRET=<256비트 이상 운영 키> make up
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
| 로그인 구현 | 흐름만 설명 (member 코드 없음) | 비밀번호(BCrypt) 컬럼·`/login`·JWT 발급(`JwtProvider`) 구현, `/me` 추가 | 실제로 토큰을 발급해 전체 흐름을 검증 |
| 공개 경로 판별 | `path.contains("/join")` 등 문자열 포함 | 경로 패턴 목록(`PathPattern`)으로 정확히 일치 | `/api/v1/orders/join-x` 같은 경로가 우회되는 문제 방지 |
| `X-Member-Id` 위장 | 처리 없음 | 클라이언트가 보낸 헤더를 항상 제거 후 토큰 값으로 설정 | 공개 경로 등에서 헤더 위장 방지 |
| API 문서 경로 | - | 공개 경로에 포함 | Swagger UI가 토큰 없이 문서를 불러오도록 |
| 401 응답 | 상태 코드만 | JSON 본문 + 경고 로그 | 원인 추적 |
| JWT secret | yml에 하드코딩 | config-service 공통 설정에 한 번 정의, `JWT_SECRET` 환경변수로 덮어쓰기 가능 (기본값은 로컬 개발용) | 운영 비밀 키 분리, 중복 제거 |
| 회원 역할 | 가상 코드 (`member.roles`) | `Role` enum + `member_roles` 테이블(V3), 가입 시 `USER`, 관리자는 환경변수로 생성 | 역할 저장·관리자 계정 확보 |
| 관리자 API | 예시 경로만 언급 | `GET /api/v1/admin/members` 구현 + 게이트웨이 라우트 추가 | 403/200 흐름을 실제로 검증 |
| 경로 매칭 | `AntPathMatcher` | `PathPattern` (공개 경로와 동일) | WebFlux 권장 방식, 일관성 |
| 공개 경로 설정 | 코드에 하드코딩 | `security.public-paths`(yml)로 이동 | 역할 규칙과 함께 설정에서 관리 |
| 토큰 파싱 | 인증·인가에서 각각 파싱 | 한 번 파싱한 Claims 재사용 | 서명 검증 중복 제거 |
| 타임아웃 설정 키 | `spring.cloud.gateway.httpclient.*` | `spring.cloud.gateway.server.webflux.httpclient.*` | 최신 Spring Cloud에서 변경 |
| 재시도 적용 대상 | product 라우트 (예시) | member 라우트 (GET만) | product 서비스는 아직 없음 |
| 재시도 상태 코드 | `statuses`만 지정 (기본 `series: SERVER_ERROR`가 남아 500도 재시도됨) | `series: []`로 해제해 502/503/504만 재시도 | 500(서버 버그)은 재시도해도 결과가 같음 |
| 라우트별 타임아웃 예시 | 가상의 느린 서비스 라우트 | 문서 라우트(`member-api-docs-route`)에 10초 | 실제 있는 라우트로 확인 |
| 서비스 디스커버리 | 05.01 Eureka 구축 후 05.02에서 Consul로 전환 | 처음부터 Consul | Eureka 단계 생략 |
| Consul 이미지 | `consul` (Docker 공식 이미지) | `hashicorp/consul:2.1` | 공식 이미지는 더 이상 갱신되지 않음 |
| member 서비스 이름 | `member-service` | `member-service` (기존 `member`에서 변경) | `lb://member-service`와 일치 |
| 비정상 인스턴스 제외 | 자동으로 제외된다고 설명 | 게이트웨이에 `query-passing: true` 설정 | 기본값(false)은 critical 인스턴스도 조회됨 |
| 등록 주소 | 기본(호스트명) | `prefer-ip-address: true` | 컨테이너 호스트명은 다른 컨테이너에서 찾을 수 없음 |
| 죽은 인스턴스 정리 | - | `health-check-critical-timeout: 1m` | 강제 종료된 인스턴스가 Consul에 계속 남는 것 방지 |
| 테스트 | - | 테스트에서 Consul 끄기(`src/test/resources/config/application.yml`), 게이트웨이는 `SimpleDiscoveryClient`로 MockWebServer 등록 | Consul 없이 `lb://` 라우팅 검증 |
| 설정 저장소 | 별도 Git 저장소 (`spring.cloud.config.server.git`) | config-service 안의 `config-repo/` 폴더 (`native` 프로필) | 별도 저장소 없이 한 저장소에서 관리 |
| 설정 파일 반영 | Git에 커밋·푸시 | compose에서 `config-repo/`를 볼륨으로 마운트 → 파일 수정 후 서비스 재시작만 하면 반영 (config-service 재빌드 불필요) | 로컬 개발 편의 |
| 클라이언트 설정 | `bootstrap.yml` | `spring.config.import: optional:configserver:` + `fail-fast: true` | bootstrap 컨텍스트는 최신 Spring Cloud에서 기본 비활성. `optional:`은 테스트에서 Config Client를 끄기 위함 |
| 공통 설정 | Eureka 주소 | Consul 설정, `jwt.secret`, actuator 노출 | 이 프로젝트의 실제 공통 설정 |
| Config Server 등록 | Eureka | Consul | 05.02에서 Consul 사용 |
| 클라이언트 테스트 | - | Config Client를 끄고 `config-repo` 파일을 `spring.config.import: file:../config-service/...`로 직접 읽음 | Config Server 없이 실제 중앙 설정으로 테스트 |
| 설정 형상 관리 | 설정 전용 Git 저장소의 커밋 이력 | 이 프로젝트 저장소의 커밋 이력 (`config-repo/`도 같은 저장소) | 별도 Git 저장소를 쓰지 않음 |
| 리프레시 예시 | `member.greeting` + `@RefreshScope` | member `jwt.expiration`(`JwtProvider` `@RefreshScope`), gateway `security.*`·`jwt.secret`·라우트 | 실제로 쓰는 설정으로 확인 |
| 게이트웨이 보안 설정 | - | `SecurityProperties`를 setter 바인딩(`var`)으로 바꾸고, 필터가 요청마다 읽음 | 생성자 바인딩(불변)이나 생성자에서 미리 파싱하면 리프레시가 반영되지 않음 |
| Spring Cloud Bus 트리거 | Git 웹훅 → config-service `/monitor` | config-monitor의 파일 감시(native `file:` 위치)가 변경을 감지해 자동 발행, 수동은 `/actuator/busrefresh` | Git 웹훅이 없음. 최신 `/monitor`는 서명 검증이 기본이라 서명 없는 요청은 403 |
| Kafka | 언급만 (설치 없음) | `apache/kafka:4.3.1` KRaft 단일 노드 (ZooKeeper 없음) | 최신 Kafka는 ZooKeeper 제거 |
| 환경 구성 | dev·stage·prod | dev·prod | stage는 prod와 같은 구조라 생략 (필요하면 `*-stage.yml` 추가) |
| dev DB | H2 인메모리 (`ddl-auto: create-drop`) | PostgreSQL 컨테이너 + Flyway (base 설정 그대로) | 운영과 같은 DB·스키마 관리 유지 |
| 기본 프로파일 | `bootstrap.yml`의 `spring.profiles.active: dev` | `spring.profiles.default: dev` | `active`는 환경변수와 섞이기 쉬움. `default`는 아무것도 지정하지 않을 때만 적용 |
| 설정 파일 우선순위 | 서비스 파일 > 프로파일 공통 파일 | 프로파일 공통 파일 > 서비스 파일 | 실제 Config Server 동작 (테스트로 확인) |
| prod 비밀 값 | `'{cipher}...'` 암호화 | 기본값 없는 `${JWT_SECRET}`, `${DB_PASSWORD}` 등 환경변수 필수 | 암호화는 다루지 않음. 값이 없으면 기동 실패로 사고 방지 |
| prod 노출 축소 | - | refresh 엔드포인트, Swagger UI, API 문서 비공개 | 운영 공격면 축소 |

## API 문서 (Swagger UI)

`make up` 후 게이트웨이의 Swagger UI에서 모든 서비스의 API 문서를 볼 수 있습니다.

- Swagger UI: http://localhost:8080/swagger-ui.html (상단 "Select a definition"에서 서비스 선택)
- 각 서비스는 `springdoc-openapi-starter-webmvc-api`로 `/v3/api-docs`(스펙 JSON)만 제공하고, UI는 게이트웨이(`springdoc-openapi-starter-webflux-ui`)가 통합 제공합니다.
- 게이트웨이는 `/{서비스}/v3/api-docs` 경로를 각 서비스의 `/v3/api-docs`로 라우팅합니다. (예: `/member/v3/api-docs`)
- 서비스 스펙의 서버 주소를 상대 경로(`/`)로 두어, "Try it out" 요청도 게이트웨이를 거쳐 전달됩니다.
- 새 서비스를 추가할 때: 서비스에 springdoc 의존성 추가 → 게이트웨이에 문서 라우트 + `springdoc.swagger-ui.urls` 항목 추가

## config-service (중앙 설정)

Spring Cloud Config Server로 각 서비스의 설정을 HTTP로 제공합니다. 책은 별도 Git 저장소를 쓰지만, 이 프로젝트는 `native` 프로필로 config-service 안의 폴더를 설정 저장소로 씁니다.

```
config-service/src/main/resources/config-repo/
├── application.yml            # 모든 서비스 공통: Consul, Kafka, jwt.secret(개발용 기본값), actuator(health, info)
├── application-dev.yml        # dev 공통: refresh/busrefresh 엔드포인트, com.example DEBUG 로그
├── application-prod.yml       # prod 공통: jwt.secret 환경변수 필수, INFO 로그
├── member-service.yml         # member 전용: 포트, DB, JPA, Flyway, JWT 만료, 관리자 계정(빈 값)
├── member-service-dev.yml     # member + dev: 관리자 기본 계정
├── member-service-prod.yml    # member + prod: DB 정보 환경변수 필수, 토큰 30분, API 문서 비공개
├── gateway-service.yml        # gateway 전용: 포트, 라우팅·필터·타임아웃·재시도, security, Swagger UI
└── gateway-service-prod.yml   # gateway + prod: Swagger UI 비공개
```

- 클라이언트(member, gateway)의 `application.yml`에는 `spring.application.name`과 Config Server 주소(`spring.config.import`)만 남아 있습니다.
- 클라이언트는 기동 시 `GET /{spring.application.name}/{프로파일}`로 설정을 받습니다. 우선순위는 아래 [프로파일별 설정](#프로파일별-설정-dev--prod)을 참고하세요.
- `${DB_URL:...}` 같은 플레이스홀더는 Config Server가 해석하지 않고 그대로 내려주며, 각 클라이언트가 자신의 환경변수로 해석합니다. 그래서 compose의 서비스별 환경변수(`DB_URL`, `CONSUL_HOST` 등)는 그대로 동작합니다.
- 클라이언트는 `fail-fast: true`라서 Config Server에 연결하지 못하면 기동에 실패합니다. (compose에서는 config-service 헬스 체크 통과 후 기동)
- 설정 위치: 기본은 jar 안의 `classpath:/config-repo/`, compose에서는 같은 폴더를 볼륨으로 마운트해 `file:/config-repo/`를 사용합니다. 파일을 고치면 config-service가 변경을 감지해 Spring Cloud Bus로 해당 서비스에 리프레시를 방송하므로, 몇 초 안에 재시작 없이 반영됩니다. (아래 동적 리프레시·Spring Cloud Bus 참고)

```bash
curl -s localhost:8888/member-service/dev        # member가 dev 에서 받는 설정 (4개 파일)
curl -s localhost:8888/gateway-service/default   # gateway가 받는 설정
curl -X POST localhost:8888/actuator/busrefresh # (수동) 모든 서비스에 리프레시 방송
```

### 프로파일별 설정 (dev / prod)

같은 이미지(jar)를 실행할 때 프로파일만 바꿔 환경별 설정을 적용합니다. 클라이언트는 `spring.profiles.default: dev`라서 지정하지 않으면 dev로 실행되고, 운영에서는 `SPRING_PROFILES_ACTIVE=prod`(환경변수)나 `-Dspring.profiles.active=prod`로 덮어씁니다.

Config Server는 서비스 이름과 프로파일로 최대 4개 파일을 합칩니다. 실제 우선순위는 다음과 같습니다(위가 높음, `ConfigServerTest`로 검증).

| 순위 | 파일 | 예 (member, prod) |
|---|---|---|
| 1 | `{서비스명}-{프로파일}.yml` | `member-service-prod.yml` |
| 2 | `application-{프로파일}.yml` | `application-prod.yml` |
| 3 | `{서비스명}.yml` | `member-service.yml` |
| 4 | `application.yml` | `application.yml` |

> 책은 `member-service.yml`이 `application-prod.yml`보다 우선한다고 설명하지만, 실제로는 **프로파일 파일이 서비스 파일보다 우선**합니다. 그래서 프로파일 공통 파일에는 서비스별로 달라야 하는 값을 넣지 않습니다.

| 항목 | dev (기본) | prod |
|---|---|---|
| `jwt.secret` | 개발용 기본값 | `JWT_SECRET` 환경변수 필수 (없으면 기동 실패) |
| DB 접속 정보 | 기본값 있음 | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` 필수 |
| 토큰 만료 | 1시간 | 30분 |
| 관리자 계정 | `admin@example.com` / `admin1234` 자동 생성 | 환경변수를 줄 때만 생성 |
| `/actuator/refresh`, `busrefresh` | 열림 | 닫힘 (설정 변경은 Bus 자동 전파로만) |
| Swagger UI, `/v3/api-docs` | 열림 | 닫힘 (404) |
| 로그 | `com.example` DEBUG | INFO |

```bash
curl -s localhost:8888/member-service/prod    # prod 에서 받는 설정 확인
SPRING_PROFILES_ACTIVE=prod JWT_SECRET=<운영 키> docker compose up -d member gateway   # 실행 중인 환경을 prod 로 전환
docker compose up -d member gateway           # 다시 dev 로
```

- compose의 `JWT_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`는 값 없이 선언되어 있어, 호스트 셸에 있을 때만 컨테이너로 전달됩니다. (빈 문자열이 전달되면 설정의 기본값이 무시되기 때문)
- prod에서도 config-repo 파일을 고치면 Bus로 자동 반영됩니다. (refresh 엔드포인트만 닫힘)

### 동적 리프레시 (`/actuator/refresh`)

config-service는 클라이언트가 기동할 때만 설정을 내려주므로, 파일을 고쳐도 실행 중인 서비스는 알지 못합니다. 각 서비스에 `POST /actuator/refresh`를 보내면 config-service에서 설정을 다시 받아 재시작 없이 적용하고, 바뀐 설정 키 목록을 응답합니다.

| 서비스 | 리프레시로 바뀌는 것 | 방식 |
|---|---|---|
| member | `jwt.expiration`, `jwt.secret` | `JwtProvider`에 `@RefreshScope` → 다음 사용 시 새 설정으로 다시 생성 |
| gateway | `security.public-paths`, `security.required-roles` | `@ConfigurationProperties` 재바인딩 → `AuthenticationFilter`가 요청마다 최신 값 사용 |
| gateway | `jwt.secret` | `JwtUtil`에 `@RefreshScope` |
| gateway | 라우트·필터·재시도·타임아웃 | Spring Cloud Gateway가 리프레시 시 라우트를 다시 불러옴 |

```bash
# 예: member의 토큰 만료 시간을 1시간 → 2시간으로
#   config-repo/member-service.yml 에서 JWT_EXPIRATION:PT1H → PT2H 수정 후
curl -X POST localhost:8081/actuator/refresh     # → ["jwt.expiration"]
# 이후 로그인 응답의 expiresIn 이 3600 → 7200

# 예: gateway에 역할 규칙 추가 (config-repo/gateway-service.yml 의 security.required-roles 수정 후)
curl -X POST localhost:8080/actuator/refresh     # → 바뀐 security.* 키 목록
```

- `@Value`로 주입한 값은 일반 빈에서 기동 시 한 번만 읽히므로, 리프레시가 필요한 빈에는 `@RefreshScope`를 붙입니다. `@ConfigurationProperties`는 setter 바인딩이면 자동으로 다시 바인딩됩니다.
- DB 접속 정보, 포트처럼 기동 시에만 쓰이는 설정은 리프레시로 바뀌지 않으며 재시작이 필요합니다.
- `/actuator/refresh`는 호출받은 인스턴스 하나만 갱신합니다. 여러 서비스·인스턴스에 한 번에 전파하는 방법은 아래 Spring Cloud Bus입니다.
- 설정 변경 이력은 이 저장소의 Git 커밋으로 남으며, 잘못된 변경은 `git revert` 후 리프레시하면 됩니다.

### Spring Cloud Bus (Kafka)로 전체 전파

인스턴스가 여러 대일 때 하나하나 `/actuator/refresh`를 호출하는 대신, Kafka의 `springCloudBus` 토픽으로 리프레시 이벤트를 방송합니다. member, gateway, config-service는 모두 이 토픽을 구독하며, 인스턴스마다 별도의 소비자 그룹이라 모든 인스턴스가 이벤트를 받습니다.

```
config-repo/member-service.yml 수정
  → config-service: 파일 감시(5초 주기)로 변경 감지 → "member-service:**" 대상 리프레시 이벤트를 Kafka에 발행
  → member 모든 인스턴스: 이벤트 수신 → config-service에서 설정 재조회 → 바뀐 키 갱신 (Keys refreshed [jwt.expiration])
  → gateway: 이벤트는 받지만 대상이 아니므로 무시
```

| 트리거 | 대상 | 방법 |
|---|---|---|
| 자동 | 바뀐 파일의 서비스 (`application.yml`이면 전체) | config-repo 파일 수정만 하면 됨 (config-monitor 파일 감시) |
| 수동 (전체) | 모든 서비스·인스턴스 | `curl -X POST localhost:8888/actuator/busrefresh` |
| 수동 (특정 서비스) | 해당 서비스의 모든 인스턴스 | `curl -X POST 'localhost:8888/actuator/busrefresh/member-service:**'` |

```bash
make logs s=member      # "Received remote refresh request.", "Keys refreshed [...]" 확인
docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list   # springCloudBus 토픽
```

- 책은 Git 웹훅이 config-service의 `/monitor`를 호출하는 방식입니다. 이 프로젝트는 Git 저장소 대신 폴더를 쓰므로, config-monitor가 native 설정 폴더(`file:/config-repo/`)를 직접 감시합니다. (jar 안의 `classpath:` 위치는 감시하지 않으므로 compose처럼 폴더를 마운트했을 때만 자동 전파됩니다)
- `/actuator/busrefresh`는 member·gateway에서도 호출할 수 있으며, 어디서 호출하든 Bus를 통해 같은 방식으로 전파됩니다.

> 주의: dev에서 `/actuator/refresh`, `/actuator/busrefresh`는 인증 없이 열려 있습니다. 특히 게이트웨이(8080)는 외부에 노출되는 포트라 누구나 (전체) 리프레시를 일으킬 수 있습니다. prod 프로파일에서는 member·gateway가 이 엔드포인트를 닫습니다. config-service의 `busrefresh`는 계속 열려 있으므로 config-service는 외부에 노출하지 않아야 합니다.

> 주의: Config Server는 인증 없이 `jwt.secret` 같은 민감한 값을 그대로 응답합니다. 로컬 개발용이며, 운영에서는 Config Server를 외부에 노출하지 않고 인증·암호화(`{cipher}`)나 Vault 등을 함께 사용해야 합니다.

### 로컬 실행 / 테스트

```bash
cd config-service
./gradlew bootRun   # Consul, Kafka 가 떠 있어야 함 (docker compose up -d consul kafka)
./gradlew test      # Consul 없이, 설정 파일 제공 여부 검증
```

- `ConfigServerTest`: 서비스별로 전용 + 공통 설정을 우선순위대로 돌려주는지, 플레이스홀더를 그대로 두는지, 전용 파일이 없는 서비스는 공통 설정만 받는지, 프로파일별 4개 파일 우선순위, prod(기본값 없음·refresh 닫힘)·dev(관리자 계정·refresh 열림) 설정
- 테스트에서는 Kafka가 없으므로 Consul과 함께 Spring Cloud Bus도 끕니다(`spring.cloud.bus.enabled: false`, member·gateway도 동일). Bus 전파는 `make up` 환경에서 확인합니다.

## gateway 서비스

Spring Cloud Gateway(WebFlux/Netty 기반, 논블로킹)로 경로별 라우팅을 수행합니다. `spring-boot-starter-webmvc`(Tomcat)와 함께 쓰면 충돌하므로 넣지 않습니다.

```
gateway/src/main/kotlin/com/example/gateway
├── GatewayApplication.kt
├── filter/
│   ├── GlobalLoggingFilter.kt               # 글로벌 필터 (모든 라우트)
│   └── AuthenticationFilter.kt              # JWT 인증 + 역할 인가 필터 (default-filters)
├── config/
│   └── SecurityProperties.kt                # security.public-paths / required-roles
└── util/
    └── JwtUtil.kt                           # JWT 서명·만료 검증, roles 추출
gateway/src/main/resources/application.yml   # 서비스 이름 + Config Server 주소만 (나머지는 config-service)
```

라우트는 **Predicate(IF: 어떤 요청을)** + **Filter(THEN: 어떤 사전/사후 작업을)** 로 구성됩니다.

### 라우팅 규칙 (`config-service/src/main/resources/config-repo/gateway-service.yml`)

| 라우트 ID | 경로 | 대상 |
|---|---|---|
| `member-service-route` | `/api/v1/members/**`, `/api/v1/admin/members/**` | `lb://member-service` (Consul에서 조회) |
| `member-api-docs-route` | `/member/v3/api-docs` | `lb://member-service`의 `/v3/api-docs` (`RewritePath`) |

### 서비스 디스커버리 (Consul)

- `lb://{서비스명}`: Spring Cloud LoadBalancer가 Consul에서 인스턴스 목록을 조회해 그중 하나로 보냅니다. 인스턴스가 늘거나 IP가 바뀌어도 라우트 설정은 그대로입니다.
- member·gateway는 기동 시 Consul에 자신을 등록하고, Consul은 10초마다 각 서비스의 `/actuator/health`를 직접 호출해 건강 상태를 확인합니다.
- 게이트웨이는 `query-passing: true`로 헬스 체크를 통과한 인스턴스만 조회합니다. 예를 들어 member의 DB가 끊기면 health가 `DOWN` → Consul이 critical로 표시 → 게이트웨이는 503을 반환합니다. DB가 돌아오면 자동으로 다시 라우팅됩니다.
- Consul UI: http://localhost:8500 (Services 탭에서 `member-service`, `gateway-service`와 헬스 체크 상태 확인)

```bash
curl -s localhost:8500/v1/catalog/services                       # 등록된 서비스 목록
curl -s 'localhost:8500/v1/health/service/member-service?passing' # 정상 인스턴스 (IP, 포트)
```

### 타임아웃 · 재시도

느린/죽은 서비스 하나가 게이트웨이 전체를 마비시키는 연쇄 장애를 막기 위한 설정입니다.

| 설정 | 범위 | 값 | 동작 |
|---|---|---|---|
| `httpclient.connect-timeout` | 전체 (글로벌) | 1000ms | 연결이 1초 안에 안 되면 실패 |
| `httpclient.response-timeout` | 전체 (글로벌) | 5s | 5초 안에 응답이 없으면 **504 Gateway Timeout** (빠른 실패) |
| 라우트 `metadata` | `member-api-docs-route` | 응답 10초 / 연결 2초 | 라우트별로 글로벌 값 재정의 |
| `Retry` 필터 | `member-service-route` | 최대 3회, 100→200→400ms 백오프 (최대 500ms) | **GET만**, 502/503/504·연결 오류·타임아웃일 때 재시도 |

- POST 등 멱등하지 않은 요청은 재시도하지 않습니다. (중복 가입·주문·결제 위험)
- 500은 재시도하지 않습니다. (서버 버그라 다시 보내도 결과가 같음)
- 재시도가 겹치면 최악의 경우 대기 시간이 `(타임아웃 × 4) + 백오프`까지 늘어날 수 있습니다. 장애 감지·격리는 06장 서킷 브레이커에서 다룹니다.

```bash
docker compose stop member    # member 중지
curl -w '%{http_code} %{time_total}s\n' http://localhost:8080/api/v1/members/me -H "Authorization: Bearer $TOKEN"
# → 연결 타임아웃 1초 × 4회 + 백오프 ≈ 4.7초 뒤 실패 (연결 실패는 Spring Cloud Gateway 기본 처리로 500)
docker compose start member
```

### 필터

| 종류 | 적용 범위 | 구현 | 동작 |
|---|---|---|---|
| 글로벌 필터 | 모든 라우트 | `GlobalLoggingFilter` (`@Component`) | 요청 ID·메서드·경로와 응답 상태·처리 시간(ms) 로깅 |
| 기본 필터 (`default-filters`) | 모든 라우트 | `AuthenticationFilter` (`AbstractGatewayFilterFactory`) | JWT 검증(실패 401) → 역할 검사(실패 403) → `X-Member-Id` 추가 |
| 게이트웨이 필터 | `member-service-route` | `AddRequestHeader` (정식 표기) | member로 가는 요청에 `X-Request-Source: gateway-service` 추가 |
| 게이트웨이 필터 | `member-service-route` | `AddResponseHeader=...` (축약 표기) | 클라이언트 응답에 `X-Response-Source: gateway-service` 추가 |

```bash
curl -i http://localhost:8080/api/v1/members/1   # 응답 헤더에 X-Response-Source 확인
make logs s=gateway                              # [Global Filter] 로그 확인
```

### 참고

- 다른 서비스 라우트는 해당 서비스를 만들 때 추가합니다.
- 최신 Spring Cloud Gateway에서는 라우트 설정 키가 `spring.cloud.gateway.server.webflux.routes`입니다. (책의 `spring.cloud.gateway.routes`에서 변경됨)

### 로컬 실행 / 테스트

```bash
cd gateway
docker compose up -d consul kafka config-service   # 서비스 디스커버리 + Bus + 중앙 설정
./gradlew bootRun   # member가 Consul에 등록되어 있어야 함
./gradlew test      # Consul 없이, MockWebServer로 member를 대체해 라우팅 검증
```

- 테스트는 Kotest `DescribeSpec` + `WebTestClient`로 작성합니다.
  - `GatewayRoutingTest`: 경로가 맞는 요청이 member로 그대로 전달되는지, 필터가 요청/응답 헤더를 추가하는지, 라우트가 없는 경로가 404인지
  - `AuthenticationFilterTest`: 유효/누락/형식 오류/위변조/만료 토큰별 통과·401, 역할별 통과·403, `X-Member-Id` 전달·위장 차단, 공개 경로 통과
  - `GatewayResilienceTest`: 503 후 성공 시 재시도로 200, 계속 실패 시 총 4번 시도, 502/504 재시도, 500·POST는 재시도 안 함, 응답 지연 시 504, GET 타임아웃 재시도 (응답 타임아웃을 300ms로 낮춰 실행)
  - `ConfigRefreshTest`: 실행 중 역할 규칙 추가 후 리프레시하면 200 → 403, 비밀 키 교체 후 리프레시하면 이전 키 토큰 401·새 키 토큰 통과 (Config Server 대신 Environment에 직접 값을 넣고 `/actuator/refresh`와 같은 재바인딩·`@RefreshScope` 갱신 수행)
  - 테스트용 토큰은 `TestTokens`로 생성합니다.
  - 테스트에서는 Config Client와 Consul을 끄고(`src/test/resources/config/application.yml`), config-service의 `config-repo` 파일을 직접 읽어 실제 중앙 설정으로 테스트합니다. 또 `spring.cloud.discovery.client.simple.instances.member-service[0].uri`로 MockWebServer 주소를 등록해 `lb://member-service` 라우팅을 그대로 검증합니다.
- MockWebServer 3는 OkHttp 5가 필요해, `build.gradle.kts`에서 Boot가 관리하는 OkHttp 버전(4.x)을 덮어씁니다.

## member 서비스

### 패키지 구조

```
member/src/main/kotlin/com/example/member
├── MemberApplication.kt   # @EnableJpaAuditing
├── api/                   # Controller, DTO(+변환 확장 함수), 예외 처리
├── auth/                  # JwtProvider(JWT 발급, roles 클레임), PasswordEncoder(BCrypt), AdminInitializer(관리자 생성)
├── config/                # OpenAPI 설정 (Bearer 인증 스키마)
├── service/               # 비즈니스 로직 (가입, 로그인, 조회)
└── domain/                # BaseEntity, Member 엔티티, Role, MemberRepository
member/src/main/resources/db/migration   # Flyway 마이그레이션 SQL
```

### 로컬 실행 (IDE / Gradle)

DB만 컨테이너로 띄우고 애플리케이션은 로컬에서 실행할 수 있습니다.

```bash
docker compose up -d consul kafka config-service member-db
cd member
DB_URL=jdbc:postgresql://localhost:5433/member ./gradlew bootRun
```

설정은 config-service의 `config-repo/member-service.yml`(+ 공통 `application.yml`)에서 받아옵니다. Config Server 주소는 `CONFIG_SERVER_URI`(기본 `http://localhost:8888`)이며, 설정 안의 플레이스홀더는 환경변수로 바꿀 수 있습니다: DB `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` / JWT `JWT_SECRET`, `JWT_EXPIRATION`(기본 `PT1H`) / 관리자 `ADMIN_EMAIL`, `ADMIN_PASSWORD`(dev 기본 `admin@example.com`/`admin1234`, prod는 없으면 생성 안 함) / 프로파일 `SPRING_PROFILES_ACTIVE`(기본 `dev`) / Consul `CONSUL_HOST`(기본 `localhost`), `CONSUL_PORT`(기본 `8500`). 기동 시 config-service와 Consul이 떠 있어야 하며, 테스트에서는 둘 다 끄고 `config-repo` 파일을 직접 읽습니다. 스키마는 Flyway가 관리하며, Hibernate는 `validate`만 수행합니다.

### DB 마이그레이션 (Flyway)

- 마이그레이션 SQL은 서비스가 소유합니다: `member/src/main/resources/db/migration`
- 애플리케이션 기동 시 Flyway가 미적용 버전을 순서대로 적용하고, 이력은 `flyway_schema_history` 테이블에 남습니다.
- 스키마 변경은 기존 파일을 수정하지 말고 새 버전 파일을 추가합니다. (예: `V2__add_password_to_members.sql`)

| 버전 | 내용 |
|---|---|
| V1 | `members` 테이블 생성 |
| V2 | `password` 컬럼 추가 (BCrypt 해시) |
| V3 | `member_roles` 테이블 생성, 기존 회원에 `USER` 부여 |
- 이미 적용된 파일을 수정하면 체크섬 불일치로 기동이 실패합니다. 로컬에서 처음부터 다시 만들려면 `make clean && make up`.

### 테스트

Kotest(JUnit5 플랫폼)로 작성하며, Docker가 실행 중이어야 합니다. (통합 테스트가 Testcontainers로 PostgreSQL을 띄움)

```bash
cd member
./gradlew test
```

| 종류 | 클래스 | 스타일 | 방식 |
|---|---|---|---|
| 단위 | `service/MemberServiceTest` | `BehaviorSpec` (Given/When/Then) | MockK로 `MemberRepository` 대체 (가입·로그인·조회, roles 클레임) |
| 단위 | `auth/AdminInitializerTest` | `DescribeSpec` | 관리자 계정 생성/중복 생략/미설정 시 생략 |
| 통합 | `api/MemberControllerTest` | `DescribeSpec` (describe/context/it) | `@SpringBootTest` + MockMvc + PostgreSQL 컨테이너 |
| 통합 | `auth/JwtProviderRefreshTest` | `DescribeSpec` | `jwt.expiration`을 바꾸고 리프레시하면 로그인 응답의 `expiresIn`이 3600 → 7200 |

- Kotest 전역 설정은 `src/test/kotlin/io/kotest/provided/ProjectConfig.kt`에 있으며, `SpringExtension`이 스펙 생성자에 스프링 빈을 주입합니다.
- Kotlin 확장 함수(`findByIdOrNull` 등)는 MockK로 직접 모킹할 수 없으므로, 내부에서 호출되는 `findById`를 모킹합니다.

### API

| Method | Path | 설명 | 인증 |
|---|---|---|---|
| POST | `/api/v1/members/join` | 회원 가입 (이메일 중복 시 409) | 공개 |
| POST | `/api/v1/members/login` | 로그인, JWT 발급 (불일치 시 401) | 공개 |
| GET | `/api/v1/members/me` | 내 정보 조회 (`X-Member-Id` 기준) | 필요 |
| GET | `/api/v1/members/{memberId}` | 회원 조회 (없으면 404) | 필요 |
| GET | `/api/v1/admin/members` | 전체 회원 목록 (역할 포함) | `ADMIN` |
| GET | `/actuator/health` | 헬스 체크 | - |
| GET | `/v3/api-docs` | OpenAPI 스펙 (JSON) | 공개 |

게이트웨이(8080)를 통해 호출합니다. 호출 예시는 [인증·인가 흐름](#인증인가-흐름-jwt--rbac)을 참고하세요.
Swagger UI에서는 로그인 API로 받은 `accessToken`을 우측 상단 **Authorize** 버튼에 입력하면 인증이 필요한 API도 "Try it out"으로 호출할 수 있습니다.
