# kotlin-msa

코틀린 + 스프링 부트로 이커머스 MSA를 단계적으로 구축하는 학습용 프로젝트입니다.
위키독스 『[속성 스프링 클라우드와 서비스 메시](https://wikidocs.net/298420)』의 흐름을 따라가며,
책의 예제를 최신 버전(Spring Boot 4 / Kotlin 2.4 / Java 25)에 맞춰 구현합니다.

## 서비스 구성

| 서비스 | 경로 | 설명 | 상태 |
|---|---|---|---|
| gateway | [`gateway/`](gateway) | API 게이트웨이 (Spring Cloud Gateway) | 05장 05절 (JWT 인증·인가, 타임아웃·재시도, Consul 디스커버리, 중앙 설정·동적 리프레시, 프로파일) |
| member | [`member/`](member) | 회원 API | 12장 04절 (WebFlux + 코루틴 `suspend` 컨트롤러·서비스, R2DBC `CoroutineCrudRepository`, 역할, 관리자 API, Consul 등록, 중앙 설정·동적 리프레시, 프로파일) |
| product | [`product/`](product) | 상품 API (목록·검색·재고·판매 상태) | 13장 05절 (상품 상세 Redis 캐시 `@Cacheable`·캐시별 TTL·변경 시 커밋 후 무효화 + DB 변경(CDC) 이벤트로 무효화, 이벤트 발행: 트랜잭셔널 아웃박스 + Debezium, SAGA: 결제 완료 이벤트로 재고 차감, 성공/실패 이벤트 발행) |
| order | [`order/`](order) | 주문 API (주문 생성·배송지 변경·취소, 상태 전이) | 12장 05절 (SAGA: 주문 생성 이벤트로 시작 → 재고 차감 성공 시 확정·결제 거절/재고 실패 시 취소, CQRS 명령·조회 모델 분리 + 이벤트 프로젝터로 동기화, WebClient + 코루틴으로 product 조회(상품별 동시) + 재시도·서킷 브레이커·폴백, 이벤트 발행: 트랜잭셔널 아웃박스 + Debezium) |
| payment | [`payment/`](payment) | 결제 API (모의 PG 승인·취소) | 11장 04절 (이벤트 발행: 트랜잭셔널 아웃박스 + Debezium, SAGA: 주문 생성 이벤트로 자동 결제 → 결제 완료/실패 이벤트, 보상: 재고 차감 실패 시 결제 취소) |
| shipping | [`shipping/`](shipping) | 배송 API (발송·배송 완료·추적) + 결제 완료 이벤트로 배송 자동 생성 | 08장 04절 (`@KafkaListener` 구독, 멱등성, 재시도·DLT) |
| config-service | [`config-service/`](config-service) | 중앙 설정 서버 (Spring Cloud Config Server, native) + 설정 변경 감지·Bus 방송, 프로파일별 설정 | 05장 05절 |
| consul | `docker-compose.yml` | 서비스 디스커버리 (HashiCorp Consul) | 05장 02절 |
| kafka | `docker-compose.yml` | 메시지 브로커 (Spring Cloud Bus 전파 + 주문 이벤트·SAGA, KRaft 단일 노드) | 05장 04절, 08장 04절, 10장 05절 |
| connect | `docker-compose.yml`, [`debezium/`](debezium) | Debezium (Kafka Connect): order·payment·product DB의 `outbox` 테이블 → Kafka 발행, product `products` 변경 → 캐시 무효화 (13.05) | 11장 04절, 13장 05절 |
| redis | `docker-compose.yml` | 분산 캐시: product의 상품 상세 (`products::{id}`) | 13장 02절 |
| elasticsearch · fluent-bit · kibana | `docker-compose.yml` (`logging` 프로파일), [`logging/`](logging) | 중앙 로그(EFK): Fluent Bit이 컨테이너 로그 파일에서 서비스 ECS 로그를 모아 Elasticsearch에 저장, Kibana(5601)로 검색. `make up-logging`으로 따로 기동 | 17장 03절 |

```
                    config-service :8888 ── ⓪ 기동 시 설정 제공 ──┬───────────────────┐
                                                                 ▼                   ▼
                         ┌──────────── consul :8500 ◀──────────────┐                 │
                         │ ② lb://member-service 조회     ① 기동 시 등록 + 헬스 체크  │
                         ▼                                         │                 │
클라이언트 ──▶ gateway :8080 ──┬─(/api/v1/members/**)───▶ member   :8081 ──▶ member-db   :5433
                               ├─(/api/v1/products/**)──▶ product  :8082 ──▶ product-db  :5434  (상품 상세 캐시 ──▶ redis :6379)
                               ├─(/api/v1/orders/**)────▶ order    :8083 ──▶ order-db    :5435
                               │                            └─ WebClient + 코루틴, 재시도·서킷 브레이커·폴백 (http://product-service 로드밸런싱, 게이트웨이 거치지 않음) ─▶ product
                               ├─(/api/v1/payments/**)──▶ payment  :8084 ──▶ payment-db  :5436
                               └─(/api/v1/shipments/**)─▶ shipping :8085 ──▶ shipping-db :5437
                                 (관리자 API /api/v1/admin/{members|products|orders|payments|shipments}/** 도 같은 서비스로)

이벤트 발행 (11.04): order·payment·product ─(비즈니스 데이터와 같은 트랜잭션)─▶ 각 DB 의 outbox 테이블 ─(WAL)─▶ connect (Debezium) ─(키=orderId)─▶ kafka
이벤트 (08.04): order ─(PAID)─▶ kafka: ecommerce.orders.paid (파티션 3) ─(그룹 shipping-service-group)─▶ shipping (@KafkaListener → 배송 READY 생성)
               처리 실패 시 총 3번 시도 → ecommerce.orders.paid.dlt (DLT)
CQRS (09.04):  order ─(생성·상태 변경)─▶ ecommerce.orders.created / ecommerce.orders.status-changed ─(그룹 order-projection-group)─▶ order 프로젝터 → order_summaries
SAGA (10.05): order ─▶ ecommerce.orders.created ─(payment-group)─▶ payment: 결제 ─┬─▶ ecommerce.payments.completed ─(product-group)─▶ product: 재고 차감
                                                                                └─▶ ecommerce.payments.failed ─▶ order: 주문 취소
              product ─┬─▶ ecommerce.stock.decreased ─(order-group)─▶ order: 주문 확정(PAID) ─▶ ecommerce.orders.paid ─▶ shipping: 배송 READY
                       └─▶ ecommerce.stock.decrease.failed ─┬─(payment-compensation-group)─▶ payment: 결제 취소(환불)   (보상, 10.04)
                                                            └─(order-compensation-group)───▶ order: 주문 취소 (사유 기록)
설정 변경 시: config-repo 파일 수정 ─▶ config-service(파일 감시) ─▶ kafka :9094 (springCloudBus 토픽) ─▶ 모든 서비스 자동 리프레시
```

클라이언트는 게이트웨이(8080)만 호출하며, 내부 서비스 주소를 알 필요가 없습니다.
게이트웨이도 서비스 주소를 고정해 두지 않고, Consul에서 서비스 이름(`member-service`, `product-service` 등)으로 조회합니다.
서비스마다 전용 DB를 가지며(Database per Service), 다른 서비스의 데이터는 ID로만 참조합니다.
각 서비스의 설정(DB, JWT, 라우팅 등)은 각 서비스가 아닌 config-service에서 한곳에 관리합니다.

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
| `security.public-paths` | `/api/v1/members/join`, `/api/v1/members/login`, `/api/v1/products/**`, `/*/v3/api-docs` | 토큰 불필요 |
| `security.required-roles` | `/api/v1/admin/**` | `ADMIN` |
| `security.required-roles` | `/api/v1/orders/**`, `/api/v1/payments/**`, `/api/v1/shipments/**` | `USER` |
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
- Spring Boot 4.2.0 (Spring MVC, Spring WebFlux(member), WebClient(order → product), Spring Data JPA, Spring Data R2DBC(member), Actuator)
- Kotlin Coroutines (member의 `suspend` 컨트롤러·서비스, order의 백그라운드 감사 로그(12.03), order → product WebClient 호출(12.05))
- Spring Cloud 2026.0.0 (Spring Cloud Gateway — WebFlux/Netty, Spring Cloud Consul Discovery, LoadBalancer, Spring Cloud Config, OpenFeign(06장, 12.05에서 WebClient로 교체))
- HashiCorp Consul 2.1 (서비스 디스커버리)
- Spring Cloud Bus + Apache Kafka 4.3 (설정 변경 전파)
- Spring for Apache Kafka (`@KafkaListener`: 서비스 간 이벤트. 07장의 Spring Cloud Stream에서 08.04에 교체, Bus는 계속 Stream 바인더 사용)
- Debezium 3.7 (Kafka Connect, PostgreSQL `pgoutput` + Outbox Event Router): 트랜잭셔널 아웃박스 발행 (11.04)
- PostgreSQL 17, Flyway
- Redis 8 + Spring Cache 추상화 (`@Cacheable`·`@CacheEvict`, Spring Data Redis·Lettuce): product 상품 상세 캐시 (13.02)
- 로깅: Logback + Spring Boot 구조화된 로깅(`logging.structured.format.console=ecs`, Elastic Common Schema JSON), SLF4J 2 fluent API `addKeyValue` (17.01)
- 중앙 로그(EFK): Elasticsearch 9.5 (내장 `logs` 데이터 스트림·LogsDB), Fluent Bit 5.2, Kibana 9.5 (17.03)
- 메트릭: Micrometer + Prometheus 레지스트리 (`/actuator/prometheus`: JVM·HTTP·Kafka·커스텀 `orders_placed_total`) (18.02)
- 분산 추적: Micrometer Tracing + OpenTelemetry 브리지 (W3C `traceparent`, MDC의 `traceId`·`spanId`, Context Propagation). 아직 내보내기 없음 (17.04)
- Gradle 9.9 (Kotlin DSL)
- Docker Compose
- API 문서: springdoc-openapi 3 (Swagger UI)
- 인증: JWT (jjwt 0.13), BCrypt (`spring-security-crypto`)
- 장애 격리: Resilience4j 2.4 (Spring Cloud Circuit Breaker)
- 테스트: Kotest 6, MockK, Testcontainers, MockWebServer

## 프로젝트 구조

```
kotlin-msa/
├── docker-compose.yml   # consul + kafka + config-service + 서비스별 DB(PostgreSQL) + 각 서비스 + gateway
├── Makefile             # make up / down / clean ...
├── debezium/            # Debezium 커넥터 설정(connectors/*.json) + 등록 스크립트(register.sh)
├── config-service/      # 중앙 설정 서버 (독립 Gradle 프로젝트)
│   ├── Dockerfile
│   └── src/main/resources/config-repo/   # 각 서비스 설정 파일 (책의 config Git 저장소 역할)
├── gateway/             # API 게이트웨이 (독립 Gradle 프로젝트)
│   ├── Dockerfile
│   └── src/
├── member/              # 회원 서비스 (독립 Gradle 프로젝트)
├── product/             # 상품 서비스
├── order/               # 주문 서비스
├── payment/             # 결제 서비스
└── shipping/            # 배송 서비스   (모두 Dockerfile + src/ 구조 동일)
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
| (추가) | 이커머스 서비스: 상품·주문·결제·배송 (독립 서비스, member 구조를 따름) | product, order, payment, shipping, gateway, config-service |
| [06.01](https://wikidocs.net/298447) | OpenFeign 선언적 REST 클라이언트: order → product 상품 조회 | order |
| [06.02](https://wikidocs.net/298446) | Feign으로 주문 서비스가 상품 정보 조회 | 06.01과 본문 동일 (반영 완료) |
| 06.03 | 장애 전파(Cascading Failure)와 서비스 격리의 필요성 | 개념 절 (06.01에서 확인한 504 문제) |
| [06.04](https://wikidocs.net/298445) | Resilience4j 서킷 브레이커: 장애 감지·격리 | order, config-service |
| [06.05](https://wikidocs.net/298444) | 재시도(Retry)와 폴백(Fallback) | order, config-service |
| 07.01~07.02 | 이벤트 기반 아키텍처, 메시지 큐(Kafka vs RabbitMQ) | 개념 절 (Kafka는 05.04에서 구성) |
| [07.03](https://wikidocs.net/298452) | Spring Cloud Stream 함수형 모델: 컨슈머 함수 + 바인딩 설정 | shipping, config-service |
| [07.04](https://wikidocs.net/298450) | 이벤트 발행: `StreamBridge`로 주문 결제 완료 이벤트 발행 | order, config-service |
| [07.05](https://wikidocs.net/298453) | 이벤트 구독: 결제 완료 이벤트로 배송 시작, 멱등성, 재시도·DLQ | shipping, config-service |
| 08.01~08.03 | Kafka 아키텍처(토픽·파티션·오프셋), 프로듀서 ACK·전송 보장, 컨슈머 그룹·리밸런싱 | 개념 절 (08.04에 반영) |
| [08.04](https://wikidocs.net/298457) | Spring Kafka로 이벤트 파이프라인 재구성: `KafkaTemplate`(파티셔닝 키) + `@KafkaListener` (07장 Stream 코드 교체) | order, shipping, config-service |
| 09.01 | CQRS 패턴의 이해 | 개념 절 |
| [09.02](https://wikidocs.net/298498) | Command 모델: 명령 객체 + 애그리거트 메서드 + Command Handler, 배송지 변경 API | order |
| [09.03](https://wikidocs.net/298499) | Query 모델: 조회 전용 테이블 `order_summaries` + 조회 리포지토리·서비스, 명령/조회 컨트롤러 분리 | order |
| [09.04](https://wikidocs.net/298500) | 쓰기 → 읽기 동기화: 듀얼 라이트 대신 이벤트(생성·상태 변경) + 프로젝터(`@KafkaListener`) | order |
| 10.01~10.03 | SAGA 패턴, 코레오그래피 vs 오케스트레이션 | 개념 절 (코레오그래피 방식으로 진행) |
| [10.04](https://wikidocs.net/298534) | 보상 트랜잭션: 재고 차감 실패 이벤트 → 결제 취소(payment) · 주문 취소(order), 멱등성 | order, payment |
| [10.05](https://wikidocs.net/298609) | 코레오그래피 SAGA 전체 파이프라인: 주문 생성 → 결제 → 재고 차감 → 주문 확정 (+ 결제 거절 경로) | order, payment, product |
| 11.01~11.03 | DB 선택, 최종 일관성, 이종 DB 동기화(Kafka Connect, Debezium) | 개념 절 (Debezium은 11.04에서 아웃박스 발행에 사용) |
| [11.04](https://wikidocs.net/298676) | 트랜잭셔널 아웃박스: 이벤트를 `outbox` 테이블에 같은 트랜잭션으로 저장 → Debezium CDC가 Kafka로 발행 | order, payment, product, docker-compose |
| 12.01~12.02 | WebFlux·Reactive Streams, 코루틴이 Reactive보다 나은 이유 | 개념 절 |
| [12.03](https://wikidocs.net/298681) | Spring Boot + 코루틴: member를 WebFlux + `suspend` 함수로 전환(JPA는 `Dispatchers.IO`), order에 `CoroutineScope.launch` 감사 로그 | member, order |
| [12.04](https://wikidocs.net/298680) | R2DBC: member를 JPA에서 Spring Data R2DBC(`CoroutineCrudRepository`)로 바꿔 DB까지 논블로킹 | member |
| [12.05](https://wikidocs.net/298682) | Feign 대신 `@LoadBalanced` WebClient + `awaitBody`(코루틴)로 order → product 호출 | order |
| 13.01 | 캐시의 종류: 로컬 캐시(Caffeine) vs 분산 캐시(Redis) | 개념 절 (분산 캐시 Redis를 13.02에서 사용) |
| [13.02](https://wikidocs.net/298684) | Spring Cache 추상화: product 상품 상세에 `@Cacheable` + Redis, 코틀린 final과 AOP 프록시(kotlin-spring 플러그인) | product, docker-compose(redis) |
| [13.03](https://wikidocs.net/298683) | Redis 활용: 캐시 JSON 직렬화·캐시별 TTL(13.02에서 적용), 기본 TTL 5분·등록된 캐시만 허용 보강. gateway 세션 캐시(Spring Session)는 적용 안 함 (JWT 무상태) | product |
| [13.05](https://wikidocs.net/298686) | 이벤트 기반 캐시 무효화: Debezium CDC로 `products` 변경 → Kafka → product가 Redis 캐시 삭제 (`@CacheEvict`와 함께) | product, debezium |
| [17.01](https://wikidocs.net/299168) | 구조화된 로깅: docker-compose에서 모든 서비스 로그를 한 줄 JSON(ECS)으로, 주요 비즈니스 로그에 `orderId`·`amount` 같은 키-값 필드 | 전 서비스, docker-compose |
| [17.02](https://wikidocs.net/299169) | 로그 수집기(Fluentd/Logstash)와 저장소(Elasticsearch) | 개념 절 (17.03에서 Fluent Bit + Elasticsearch로 구성) |
| [17.03](https://wikidocs.net/299170) | 중앙 로그 검색: Elasticsearch + Fluent Bit + Kibana(EFK)를 compose `logging` 프로파일로, Kibana Discover에서 `orderId`로 서비스 횡단 검색 | docker-compose, logging |
| [17.04](https://wikidocs.net/299171) | 로그 상관관계 ID: Micrometer Tracing으로 모든 로그에 `traceId`, HTTP는 `traceparent` 헤더, SAGA(아웃박스 → Debezium → Kafka)는 메시지 헤더로 전파 → 주문 하나의 전 과정을 `traceId` 하나로 검색 | 전 서비스, debezium |
| [18.01](https://wikidocs.net/299175) | Prometheus: Pull(scrape) 방식 시계열 메트릭 수집, 레이블, PromQL | 개념 절 (서비스 쪽 노출은 18.02) |
| [18.02](https://wikidocs.net/299177) | Micrometer + Actuator: 모든 서비스가 `/actuator/prometheus`로 JVM·HTTP·Kafka 메트릭 노출(공통 레이블 `application`), order에 비즈니스 메트릭 `orders_placed_total` | 전 서비스 |

## 빠른 시작

Docker와 `make`가 필요합니다.

```bash
make up
```

한 번에 다음을 수행합니다.

1. Consul, Kafka, PostgreSQL 컨테이너 구동 (헬스 체크 통과까지 대기)
2. config-service 이미지 빌드 및 기동 → Consul에 `config-service`로 등록, 설정 폴더 감시 시작
3. member·product·order·payment·shipping 이미지 빌드 및 기동 → config-service에서 설정을 받아오고, Flyway가 각자의 DB 스키마 초기화, Consul에 `{서비스}-service`로 등록
4. gateway 이미지 빌드 및 기동 → config-service에서 설정을 받아오고, Consul에 `gateway-service`로 등록
5. 모든 서비스의 `/actuator/health`가 `UP`이 될 때까지 대기
6. Debezium 커넥터 등록 (`debezium/register.sh`: order·payment·product의 `outbox` → Kafka, product의 `products` 변경 → 캐시 무효화 토픽, RUNNING까지 대기)
7. Consul의 각 서비스 헬스 체크가 `passing`이 될 때까지 대기 (게이트웨이는 passing 인스턴스로만 라우팅)

| 명령 | 설명 |
|---|---|
| `make up` | Consul + Kafka + config-service + 서비스별 DB + 스키마 초기화 + 모든 서비스 + gateway 기동 |
| `make down` | 중지 (DB 데이터 유지) |
| `make clean` | 중지 + DB 볼륨 삭제 |
| `make logs` | 전체 로그 보기 (`make logs s=gateway`처럼 서비스 지정 가능) |
| `make ps` | 컨테이너 상태 |
| `make db` | psql 접속 (기본 member, `make db s=order`처럼 서비스 지정) |
| `make connectors` | Debezium 커넥터 상태 (`RUNNING`이어야 이벤트가 나감) |
| `make up-logging` | 중앙 로그(EFK) 기동 + Kibana 데이터 뷰 등록 (메모리 약 2GB 추가, [로그](#로그-구조화된-로깅-1701) 참고) |
| `make down-logging` | 중앙 로그만 중지 (수집한 로그는 유지) |

호스트 포트 기본값과 변경용 환경변수:

| 서비스 | 기본 포트 | 환경변수 |
|---|---|---|
| gateway | `8080` | `GATEWAY_PORT` |
| member | `8081` | `MEMBER_PORT` |
| product / order / payment / shipping | `8082` / `8083` / `8084` / `8085` | `PRODUCT_PORT` / `ORDER_PORT` / `PAYMENT_PORT` / `SHIPPING_PORT` |
| member-db | `5433` | `MEMBER_DB_PORT` |
| product-db / order-db / payment-db / shipping-db | `5434` / `5435` / `5436` / `5437` | `PRODUCT_DB_PORT` / `ORDER_DB_PORT` / `PAYMENT_DB_PORT` / `SHIPPING_DB_PORT` |
| consul (UI·API) | `8500` | `CONSUL_PORT` |
| config-service | `8888` | `CONFIG_PORT` |
| kafka (호스트용 리스너) | `9094` | `KAFKA_PORT` |
| connect (Kafka Connect REST) | `8086` | `CONNECT_PORT` |
| redis | `6379` | `REDIS_PORT` |
| elasticsearch / kibana (`make up-logging`) | `9200` / `5601` | `ELASTICSEARCH_PORT` / `KIBANA_PORT` |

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
| 미래 서비스 라우트 | product/order 라우트 미리 등록 | 서비스 생성 시 추가 (이후 product·order·payment·shipping 추가) | 없는 서비스로 라우팅하면 오류만 발생 |
| 호스트 포트 | DB 5432 | DB 5433 | 로컬 다른 프로젝트와 충돌 회피 |
| 로그인 구현 | 흐름만 설명 (member 코드 없음) | 비밀번호(BCrypt) 컬럼·`/login`·JWT 발급(`JwtProvider`) 구현, `/me` 추가 | 실제로 토큰을 발급해 전체 흐름을 검증 |
| 공개 경로 판별 | `path.contains("/join")` 등 문자열 포함 | 경로 패턴 목록(`PathPattern`)으로 정확히 일치 | `/api/v1/orders/join-x` 같은 경로가 우회되는 문제 방지 |
| `X-Member-Id` 위장 | 처리 없음 | 클라이언트가 보낸 헤더를 항상 제거 후 토큰 값으로 설정 | 공개 경로 등에서 헤더 위장 방지 |
| API 문서 경로 | - | 공개 경로에 포함 | Swagger UI가 토큰 없이 문서를 불러오도록 |
| 401 응답 | 상태 코드만 | JSON 본문 + 경고 로그 | 원인 추적 |
| JWT secret | yml에 하드코딩 | config-service 공통 설정에 한 번 정의, `JWT_SECRET` 환경변수로 덮어쓰기 가능 (기본값은 로컬 개발용) | 운영 비밀 키 분리, 중복 제거 |
| 회원 역할 | 가상 코드 (`member.roles`) | `Role` enum + `member_roles` 테이블(V3, 12.04부터 `members.roles` 배열 컬럼), 가입 시 `USER`, 관리자는 환경변수로 생성 | 역할 저장·관리자 계정 확보 |
| 관리자 API | 예시 경로만 언급 | `GET /api/v1/admin/members` 구현 + 게이트웨이 라우트 추가 | 403/200 흐름을 실제로 검증 |
| 경로 매칭 | `AntPathMatcher` | `PathPattern` (공개 경로와 동일) | WebFlux 권장 방식, 일관성 |
| 공개 경로 설정 | 코드에 하드코딩 | `security.public-paths`(yml)로 이동 | 역할 규칙과 함께 설정에서 관리 |
| 토큰 파싱 | 인증·인가에서 각각 파싱 | 한 번 파싱한 Claims 재사용 | 서명 검증 중복 제거 |
| 타임아웃 설정 키 | `spring.cloud.gateway.httpclient.*` | `spring.cloud.gateway.server.webflux.httpclient.*` | 최신 Spring Cloud에서 변경 |
| 재시도 적용 대상 | product 라우트 (예시) | `default-filters`로 모든 라우트 (GET만) | 서비스가 늘어 라우트마다 같은 필터를 반복하지 않도록 |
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
| 이커머스 서비스 | 장마다 product/order 일부 코드만 등장 | 상품·주문·결제·배송을 독립 서비스로 먼저 완성 (서비스 간 호출 없음) | 서비스 간 연동(06장 동기 호출, 07장 이벤트)을 붙일 토대 |
| 주문 상품 정보 | 상품 서비스 조회 | 06.01부터 Feign으로 상품을 조회해 판매 상태·재고를 확인. 상품명·단가는 아직 클라이언트 값 저장 | 단계적으로 연동 |
| Feign 응답 DTO | `id, name, price, stockQuantity` | `status`(문자열) 추가 | 판매 중지 상품 주문을 막기 위해. product의 enum에 의존하지 않도록 문자열 |
| 재고 부족 | `IllegalArgumentException` (400) | `check` → 409, 판매 중지도 409 | 요청 형식이 아니라 현재 상태 문제 (이 프로젝트의 예외 규칙) |
| 없는 상품 | - | product의 404(`FeignException.NotFound`, 12.05부터 `WebClientResponseException.NotFound`)를 400으로 변환 | 주문 요청이 잘못된 것 |
| 여러 상품 주문 | 단일 `productId` | 주문 항목마다 상품 조회 | 이 프로젝트의 주문은 여러 항목 |
| Feign 서킷 브레이커 설정 키 | `feign.circuitbreaker.enabled` | `spring.cloud.openfeign.circuitbreaker.enabled` | 최신 Spring Cloud OpenFeign에서 변경 |
| `resilience4j-feign` 의존성 | 추가 | 넣지 않음 | Resilience4j 자체 Feign 데코레이터용. Spring Cloud 연동은 `spring-cloud-starter-circuitbreaker-resilience4j`만으로 동작 |
| 서킷 이름 | Feign `name`(`product-service`)과 자동으로 일치한다고 설명 | `CircuitBreakerNameResolver` 빈으로 Feign `name`을 쓰게 지정 | 기본 이름은 메서드 단위(`ProductServiceClient#getProduct(Long)`)라 `instances.product-service` 설정이 적용되지 않음 |
| 실패로 볼 예외 | 모든 예외 (예시로 `ignore-exceptions` 주석) | 4xx(`FeignException$FeignClientException`)는 무시 | 없는 상품(404)이 많다고 서킷이 열리면 안 됨 |
| `minimum-number-of-calls` | 생략 (기본 100) | 10 명시 | 몇 번 호출된 뒤 판단하는지 설정에서 드러나게 |
| 타임아웃 | 언급 없음 | Feign 연결 1초·읽기 2초, TimeLimiter 4초 (06.05에서 3초 → 4초) | Spring Cloud Circuit Breaker는 TimeLimiter(기본 1초)도 함께 걸고, Feign 기본 타임아웃(10초·60초)은 게이트웨이(5초)보다 길다 |
| 장애 시 응답 | 06.04: 예외 / 06.05: 폴백 응답으로 "부드러운 메시지" | 폴백 응답을 받으면 503 + "일시적인 오류로 주문할 수 없습니다. 잠시 후 다시 시도해주세요." | 책의 시나리오대로 하되, 500 대신 의미가 맞는 503 |
| 재시도 적용 방식 | `resilience4j.retry.instances.product-service` 설정만 추가 | 같은 설정 + `RetryCapability`(Feign `Client` 래퍼)가 이 설정으로 재시도 | Spring Cloud Circuit Breaker는 Retry를 적용하지 않아 설정만으로는 아무 일도 안 일어남. 폴백이 있으면 예외가 밖으로 나오지 않아 서킷 바깥 재시도도 불가 → 서킷 안쪽 HTTP 호출 단계에서 재시도 |
| 재시도 대상 | `FeignException$ServiceUnavailable`, `TimeoutException` | `IOException`(연결 실패·읽기 타임아웃), 502/503/504 응답(`RetryableStatusException`), **GET만** | Client 단계에서는 Feign 예외가 아니라 IO 예외·상태 코드로 보임. 500은 버그라 제외, POST는 중복 위험 (게이트웨이 04.05와 같은 기준) |
| 폴백 구현 | `fallback` (고정 클래스) | `fallbackFactory` | 실패 원인을 알아야 없는 상품(404)을 '장애'로 덮지 않고 400으로 돌려줄 수 있음 |
| 폴백 응답 표시 | `price = -1` 등 특수값 | `status = "UNAVAILABLE"` + `unavailable` 속성 | 의미가 드러나는 표시. `OrderService`는 이 값만 확인 |
| TimeLimiter | - | 3초 → 4초 | 재시도(연결 1초 × 3 + 대기)를 포함한 호출 전체의 상한. 게이트웨이(5초)보다 짧게 |
| 서킷 상태 확인 | - | dev에서 `/actuator/circuitbreakers`, `/actuator/circuitbreakerevents` 노출 (health에는 넣지 않음) | health에 넣으면 서킷 OPEN 시 order까지 DOWN → Consul이 order를 빼 버림 |
| LoadBalancer 의존성 | 언급 없음 | `spring-cloud-starter-loadbalancer` 명시 | `@FeignClient(name=...)`를 서비스 이름으로 찾으려면 필요 |
| Kafka 브로커 주소 | `localhost:9092` (서비스마다) | `spring.kafka.bootstrap-servers: ${KAFKA_BROKERS:localhost:9094}`를 공통 설정(`config-repo/application.yml`)에 한 번 | 호스트용 리스너는 9094 (05.04 Bus 구성), compose 안에서는 `kafka:9092` |
| 직렬화기·역직렬화기·acks 위치 (08.04) | `spring.kafka.producer.*` / `spring.kafka.consumer.*` (yml) | 코드 (08.04 `order/event/KafkaProducerConfig` → 11.04부터 발행은 Debezium, `shipping/event/KafkaConsumerConfig`) | Bus의 Stream Kafka 바인더도 `spring.kafka.*`를 가져다 씀 → yml에 JSON 직렬화기를 넣으면 Bus 메시지가 깨짐 |
| JSON 직렬화기 | `JsonSerializer` / `JsonDeserializer` | `JacksonJsonSerializer` / `JacksonJsonDeserializer` (스프링의 `JsonMapper` 사용) | Spring Kafka 4는 Jackson 3용 클래스를 따로 둠 (기존 클래스는 Jackson 2용, deprecated) |
| 타입 정보 | `spring.json.trusted.packages: com.ecommerce.shipping.event` | 발행자는 타입 헤더를 붙이지 않고(`noTypeInfo()`), 구독자는 항상 자기 `OrderPaidEvent`로 읽음 (`VALUE_DEFAULT_TYPE`) | 책 설정은 `__TypeId__` 헤더의 **발행자 클래스**(`com.ecommerce.order.event...`)를 찾으므로 패키지가 다른 서비스 간에는 동작하지 않음 |
| `auto-offset-reset: earliest` | yml 전체 | `@KafkaListener(properties = ["auto.offset.reset=earliest"])` | yml에 두면 Bus의 익명 그룹도 옛 리프레시 이벤트를 다시 읽음 |
| `acks: all` | 데이터 무결성을 위해 설정 | 명시는 하되 Kafka 3.0+ 기본값 (`enable.idempotence=true`와 함께). 11.04부터는 Debezium(Kafka Connect)의 프로듀서가 보내며 기본값 그대로 | 기본값이라 바뀌는 동작은 없음 |
| 토픽 생성 | 언급 없음 (브로커 자동 생성) | order가 `NewTopic` Bean으로 파티션 3개 생성 (기존 1개짜리 토픽은 KafkaAdmin이 3개로 늘림) | 파티셔닝 키를 쓰려면 파티션이 여러 개여야 의미가 있음. 토픽은 발행자가 소유 |
| 실패 처리 (08.04) | 컨슈머 코드만 (예외 처리 없음) | `DefaultErrorHandler`(1초→2초, 총 3번) + `DeadLetterPublishingRecoverer` → `ecommerce.orders.paid.dlt`, 역직렬화기는 `ErrorHandlingDeserializer`로 감쌈 | 07.05의 재시도·DLQ 동작 유지. 깨진 JSON은 재시도 없이 바로 DLT (안 감싸면 같은 메시지에서 무한 실패) |
| `RECEIVED_KEY` 헤더 | `key: String` | `key: String?` (`required = false`) | 키 없이 보낸 메시지(Stream 시절 메시지 등)도 처리 |
| 발행 시점 | 주문 생성·결제 처리(`createAndPayOrder`) 끝에서 결제 성공을 가정하고 발행 | 주문이 `PAID`로 바뀔 때 (`PATCH /api/v1/admin/orders/{id}/status`) | 결제 연동 전까지는 관리자 상태 변경이 "결제 완료" 역할 |
| 발행 타이밍 | 트랜잭션 안에서 바로 `streamBridge.send` / `kafkaTemplate.send` | (07~10장) 스프링 이벤트 → `@TransactionalEventListener(AFTER_COMMIT)`에서 발행 → (11.04) 같은 트랜잭션으로 outbox 저장 | 커밋 전에 보내면 롤백돼도 이벤트가 나감. 커밋 후 발행은 실패하면 유실 → 아웃박스로 해결 |
| 이벤트 금액 타입 | `BigDecimal` | `Long` | 이 프로젝트의 금액은 모두 원 단위 `Long` |
| 이벤트 필드 | 주문 ID·회원 ID·총액·주문 항목 | + 받는 사람 이름·연락처·주소 | 07.05에서 shipping이 order를 다시 호출하지 않고 배송을 만들 수 있도록 |
| 배송지 정보 | 이벤트에 없어 생략 (이벤트를 풍부하게 하거나 order 동기 호출 제안) | 07.04에서 이벤트에 받는 사람 정보를 넣어 그대로 사용 | 배송 엔티티가 받는 사람 정보를 필수로 가짐. 동기 호출은 order 장애에 다시 묶임 |
| DLQ (07.05) | 기본으로 동작한다고 설명 | `enable-dlq: true` 명시 (재시도 `max-attempts: 3`, 1초→2초 백오프) | Kafka 바인더는 DLQ가 기본으로 꺼져 있어, 실패 메시지가 로그만 남고 건너뛰어짐. 08.04에서 Spring Kafka 에러 핸들러로 교체 |
| 재시도 횟수 | "3번 더" | 총 3번 (첫 시도 포함) | 07.05: 바인더의 `max-attempts`는 첫 시도 포함. 08.04: `ExponentialBackOffWithMaxRetries(2)` = 재시도 2번 |
| 수동 배송 생성 | - | 관리자 `POST /api/v1/admin/shipments`는 그대로 둠 | 이벤트를 놓쳤을 때의 복구 수단. 이미 있으면 409, 이벤트는 멱등하게 건너뜀 |
| 명령 객체 (09.02) | `CreateOrderCommand(memberId, productId, quantity, shippingAddress)` (상품 1개) | 주문 항목 목록 + 받는 사람·연락처·주소, 변경·취소 명령에도 `memberId` | 이 프로젝트의 주문은 여러 상품. 내 주문인지 핸들러가 확인 (책의 취소 명령은 누구 주문이든 취소 가능) |
| 상태 이름·변경 가능 시점 | `PENDING`에서만 배송지 변경·취소 | 배송지 변경은 `CREATED`에서만, 취소는 `CREATED`·`PAID`에서 (기존 규칙 유지) | `PAID` 시점의 배송지가 이벤트로 shipping에 전달되므로(07.05), 그 뒤 바꾸면 주문·배송 주소가 어긋남 |
| 배송지 변경 범위 | 주소만 (`newAddress`) | 받는 사람·연락처·주소를 통째로 | 배송지 = 세 값의 묶음 |
| 명령 응답 | 생성: 201 + `Location`, 빈 본문 / 변경·취소: 200 빈 본문 | 생성: 201 + `Location` + `{"id": N}` / 변경·취소·관리자 상태 변경: 204 | 명령은 결과 데이터를 돌려주지 않되, 클라이언트가 헤더를 파싱하지 않아도 되게 ID만. 본문이 없으면 204가 정확 |
| 조회 위치 | 다음 절(09.03)에서 | 명령(`OrderService`)과 조회(`OrderQueryService`)를 지금 클래스부터 분리. 조회는 아직 쓰기 모델을 그대로 읽음 | 09.03에서 조회 쪽만 바꾸면 되도록 |
| 읽기 모델 필드 (09.03) | `productName`(상품 1개), `totalAmount: BigDecimal` | 대표 상품명(첫 항목) + `itemCount`, `Long` | 주문이 여러 상품. 화면에서 "키보드 외 1건"으로 표시 |
| 목록 응답 | `OrderSummary` 엔티티를 그대로 JSON으로 | `OrderSummaryResponse` DTO | 엔티티를 API 계약으로 노출하지 않음 |
| 읽기 모델을 쓰는 조회 | 내 주문 목록 | 내 주문 목록만. 상세·관리자 목록은 쓰기 모델 그대로 | 상세는 항목·배송지까지 필요하고 방금 바꾼 값이 바로 보여야 함 (요약 모델로는 부족) |
| 기존 주문 | (새 프로젝트라 없음) | `V2` 마이그레이션에서 기존 주문을 `order_summaries`로 한 번 옮김 | 이미 있는 주문이 목록에서 사라지지 않도록 |
| 동기화 이벤트 (09.04) | `OrderCreatedEvent`, `OrderCancelledEvent` | `OrderCreatedEvent` + `OrderStatusChangedEvent`(결제·배송·취소 모든 전이) | 취소만 반영하면 결제·배송 상태가 목록에 안 바뀜 |
| 프로젝터의 상품명 | 프로젝터가 Feign으로 product 조회 | 이벤트에 주문 시점 상품명(스냅숏)을 담아 그대로 사용 | 주문에 이미 스냅숏이 있음. 프로젝터가 product 장애에 묶이지 않음 |
| 프로젝터 실패 처리 | 예외를 로그만 남기고 삼킴 | 예외를 던져 재시도(0.5초부터 4번) → `<토픽>.dlt` | 삼키면 읽기 모델이 조용히 틀어짐. 상태 변경이 생성보다 먼저 오는 경우(토픽이 달라 순서 보장 없음)도 재시도로 해결 |
| 중복 이벤트 | - | 생성은 이미 있으면 건너뜀, 상태 변경은 같은 값을 덮어써도 결과 동일 | 최소 한 번 전달 (07.05와 같은 이유) |
| 이벤트 역직렬화 (order) | `spring.kafka.consumer.value-deserializer: JsonDeserializer` | 부트 기본 `StringDeserializer` + `StringJacksonJsonMessageConverter` Bean (리스너 파라미터 타입으로 변환) | 리스너마다 이벤트 타입이 다름. yml을 건드리지 않아 Bus에 영향 없음 (08.04) |
| 09.03~09.04 사이 주문 | (새 프로젝트라 없음) | `V3` 마이그레이션으로 빠진 요약 추가·상태 맞춤 | 프로젝터 도입 전에는 이벤트가 없었음 |
| 환불 상태 (10.04) | `PaymentStatus.REFUNDED` | 기존 `CANCELLED`(취소 = 환불) 재사용, `PaymentGateway.cancel`로 PG 환불 | 이미 결제 취소가 환불 의미로 있음 |
| 환불 대상 조회 | `findByOrderId` (주문당 결제 하나 가정) | 주문의 **승인된** 결제 (`findByOrderIdAndStatus(APPROVED)`) | 실패·취소 이력이 함께 있을 수 있음. 승인 결제는 부분 유니크 인덱스로 최대 하나 |
| 환불 멱등성 | `REFUNDED`면 건너뜀 | 승인 결제가 없고 취소된 결제만 있으면 건너뜀, 결제가 아예 없으면 예외 → 재시도 후 DLT | 결제 완료 뒤에만 오는 이벤트라, 결제가 없다면 사람이 확인해야 할 이상 상황 |
| 주문 취소 사유 | `order.cancel(reason)` (저장 방식은 생략) | `orders.cancel_reason` 컬럼(V4) + 상세 응답 `cancelReason`. 이미 취소면 건너뜀 (첫 사유 유지) | 왜 취소됐는지 고객·운영자가 볼 수 있게 |
| 보상 이벤트 클래스 | 공통 모듈 또는 각 서비스 | payment·order가 각자 필요한 필드만 (`saga/StockDecreaseFailedEvent`) | 공유 라이브러리를 두지 않음 (07장과 같은 원칙) |
| 주문 확정 상태 (10.05) | `CONFIRMED` (새 상태) | 기존 `PAID`로 전이 → `OrderPaidEvent`로 배송 생성 | 결제·재고가 모두 끝난 시점이 곧 기존 '결제 완료'. 상태를 늘리면 배송·목록·관리자 전이를 모두 고쳐야 함 |
| 결제 거절 | (다루지 않음, 결제는 항상 성공 가정) | `PaymentFailedEvent` → `ecommerce.payments.failed` → order가 사유와 함께 취소 | 모의 PG도 한도 초과로 거절함. 거절 시 주문이 `CREATED`에 영영 머묾 |
| 결제 수단·금액 | 이벤트에서 꺼냄 (예시 값) | 금액은 주문 총액, 수단은 `CARD`로 가정 | 주문에 결제 수단이 없음 |
| 재고 차감 범위 | 상품 하나(`productId`, `quantity`) | 주문의 모든 항목을 **전부 아니면 전무**로 (하나라도 부족하면 아무것도 차감 안 함) | 주문은 여러 상품. 일부만 차감되면 되돌리기가 복잡 |
| 재고 동시성 | (언급 없음) | 상품을 `SELECT ... FOR UPDATE`로 id 순서대로 잠금 | 같은 상품을 동시에 사는 주문이 재고를 넘겨 차감하지 않게. 순서를 맞춰 교착 방지 |
| 재고 차감 멱등성 | (언급 없음) | `stock_deductions`(주문 ID 기본 키, V2)에 결과를 같은 트랜잭션으로 기록, 있으면 건너뜀 | 같은 결제 완료 이벤트가 다시 오면 재고가 두 번 빠짐 |
| 결제 멱등성 | (언급 없음) | 이 주문의 결제 기록(승인·실패)이 있으면 건너뜀 | 같은 주문 생성 이벤트로 두 번 결제하지 않게 |
| 재고 부족 처리 | 예외 → 실패 이벤트 | 예외 대신 실패 이벤트로 정상 종료 (재시도 안 함). 시스템 장애(DB 등)만 재시도 → DLT | 재고 부족은 재시도해도 결과가 같은 비즈니스 실패 |
| `payment-group` 시작 위치 | (기본값) | `auto.offset.reset=latest` | `ecommerce.orders.created`에는 09.04부터 쌓인 옛 주문 이벤트가 있음. 처음 배포 때 이것들을 결제하면 안 됨 |
| 수동 결제·상태 변경 API | (SAGA로 대체) | 그대로 둠 (운영자 개입·테스트용) | SAGA가 멈췄을 때(DLT 등) 사람이 마무리할 수단 |
| 아웃박스 적용 범위 (11.04) | order의 `OrderCreated` 예시 | order·payment·product의 모든 이벤트 (주문 3종, 결제 2종, 재고 2종) | 한 단계라도 유실되면 SAGA가 멈춤 |
| outbox 저장 위치 | 서비스 코드에서 `outboxRepository.save(...)` | 서비스는 그대로 스프링 이벤트를 던지고, `*EventRecorder`(`@EventListener`)가 같은 트랜잭션에서 `Outbox.put` | 08~10장의 서비스 코드를 바꾸지 않음. `Propagation.MANDATORY`로 트랜잭션 밖 저장을 막음 |
| outbox 컬럼 | `id`, `aggregate_type`, `aggregate_id`, `event_type`, `payload` | + `topic`, `created_at`. Event Router가 `topic` 값을 그대로 토픽 이름으로 씀 | 기존 토픽 이름(`ecommerce.*`)과 구독자를 그대로 두기 위해. 책 방식(`aggregate_type` 기준)이면 `outbox.event.Order` 같은 토픽이 됨 |
| `payload` 타입 | JSON | `TEXT` | `jsonb`는 저장할 때 키 순서·공백을 바꿈. 지금까지 보내던 JSON 문자열을 그대로 보내기 위해 |
| Kafka 메시지 모양 | (언급 없음) | 키 = `aggregate_id`(orderId), 값 = `payload` 그대로, 헤더 `id`·`eventType`·`aggregateType`. Debezium 문맥 헤더는 끔 (`extended.headers.enabled=false`) | 구독자(shipping·프로젝터·SAGA 리스너)를 한 줄도 고치지 않음 |
| outbox 행 삭제 | (선택) 발행 후 삭제 | `OutboxCleaner`가 7일(`outbox.retention`) 지난 행을 1시간마다 삭제 | Debezium은 WAL을 읽으므로 언제 지워도 발행에 영향 없음. 며칠은 남겨 무엇이 나갔는지 확인 |
| 커넥터 등록 | (Kafka Connect REST 예시) | 설정 파일 `debezium/connectors/*.json` + `make up`이 `register.sh`로 PUT (멱등) | outbox 테이블(Flyway)이 생긴 뒤 등록해야 함 |
| 테스트 | - | Testcontainers로 Postgres(`wal_level=logical`)·Kafka·Debezium Connect를 띄우고 저장소의 커넥터 설정을 그대로 등록 | 이벤트가 운영과 같은 경로(outbox → Debezium → Kafka)로 나가는지 검증 |
| 12.03 member의 DB 접근 | `memberRepository.save`를 suspend로 가정 (실제로는 12.04 R2DBC 전까지 없음) | 블로킹 JPA를 `BlockingTransactions`로 `Dispatchers.IO`에서 실행 | Netty 이벤트 루프 스레드에서 JDBC를 부르면 그동안 다른 요청을 전혀 처리하지 못함 |
| 12.03 트랜잭션 | `@Transactional`을 뺌 (트랜잭션 없음) | `TransactionTemplate`으로 한 IO 스레드 안에서 트랜잭션 (`write`/`read`) | `@Transactional`은 suspend 함수에 쓸 수 없지만(JPA 트랜잭션은 스레드에 묶임) 중복 확인 + 저장은 한 트랜잭션이어야 함 |
| 12.03 BCrypt | (언급 없음) | 해시·검증을 `Dispatchers.Default`(CPU 작업용)에서 | BCrypt는 일부러 느린 CPU 작업(수십~수백 ms)이라 이벤트 루프를 막음 |
| 12.03 감사 로그 스코프 | 서비스마다 `CoroutineScope(Dispatchers.IO)` | Bean 하나(`ApplicationCoroutineScope`): `SupervisorJob` + 예외 핸들러 + 종료 시 실행 중 작업을 5초까지 기다린 뒤 취소 | 직접 만든 스코프는 한 작업의 예외로 스코프 전체가 취소되고, 앱 종료 때 작업이 조용히 끊김 |
| 12.03 감사 로그 시점 | `createOrder` 안에서 `launch` | 주문 커밋 후(`@TransactionalEventListener(AFTER_COMMIT)`)에 `launch` | 트랜잭션 안에서 launch 하면 롤백된 주문도 감사 로그가 남음 |
| 12.03 order 웹 스택 | `createOrder`를 suspend로 | order는 Spring MVC·JPA 그대로, 감사 로그만 코루틴 (12.05에서 상품 호출도 코루틴) | 책도 WebFlux 전환은 member만 다룸. order는 JPA·Kafka 리스너가 모두 블로킹 |
| 12.05 적용 범위 | order 전체가 suspend + R2DBC라고 가정 | 상품 호출만 WebClient + 코루틴, `createOrder`·주문 생성 컨트롤러만 suspend. 웹은 Spring MVC(suspend 핸들러는 MVC 비동기 처리), DB는 JPA 그대로 | order의 아웃박스·SAGA·프로젝터·Kafka 리스너가 모두 JPA 트랜잭션 위에 있어 전체 전환은 범위가 너무 큼 |
| 12.05 안정성 장치 | 언급 없음 (`catch (e: Exception) { null }`) | 06.04~06.05의 서킷 브레이커·재시도·타임 리미터·폴백을 `resilience4j-kotlin`의 `executeSuspendFunction`으로 그대로 유지. 404만 400, 나머지 장애는 "조회 불가" → 503 | 모든 예외를 `null`로 삼키면 장애와 없는 상품을 구분 못 하고 서킷도 없음 |
| 12.05 상품 조회 방식 | 상품 하나를 조회 | 주문 줄마다 `async`로 동시에 보내고 줄 순서대로 `await` (`supervisorScope`) | 코루틴을 쓰는 이점. 전체 시간 ≈ 가장 느린 응답 하나 (Feign은 합). 실패 메시지는 늘 첫 줄 기준 |
| 12.05 트랜잭션 | (언급 없음) | 클래스 `@Transactional` 제거 → 다른 명령은 메서드마다, `createOrder`는 HTTP 호출을 트랜잭션 밖에서 하고 저장만 `TransactionTemplate`으로 `Dispatchers.IO`에서 | JPA 트랜잭션은 스레드에 묶여 suspend 함수에 `@Transactional`을 쓸 수 없음. 덤으로 HTTP 응답을 기다리는 동안 DB 커넥션을 잡지 않음 |
| 12.05 타임아웃·재시도 대상 | - | Netty `HttpClient`에 연결 1초·응답 2초(`clients.*`), 재시도는 `WebClientRequestException`(연결 실패·응답 타임아웃)과 502/503/504 | Feign `Client` 래퍼(`RetryCapability`)·`CircuitBreakerNameResolver`가 필요 없어져 삭제 |
| 12.05 테스트 | - | 주문 생성 POST는 MockMvc `asyncDispatch()`로 결과를 기다림 (`awaitAsync()`) | suspend 핸들러는 첫 응답이 '비동기 시작'일 뿐 |
| 13.02 캐시 무효화 | `@Cacheable`만 (`@CacheEvict`는 소개만) | 정보 수정·재고·상태 변경에 `@CacheEvict`, SAGA 재고 차감은 `CacheManager`로 차감한 상품들을 지움. TTL 10분 | order가 주문마다 이 API로 판매 상태·재고를 확인하므로, 옛 값이 남으면 품절·판매 중지 상품이 주문됨 |
| 13.02 무효화 시점 | (언급 없음) | `transactionAware()`: 넣기·지우기를 DB 커밋 뒤로 | 커밋 전에 지우면 그 사이 다른 요청이 옛 값을 다시 캐시하고, 롤백돼도 이미 지워짐 |
| 13.02 직렬화 | (언급 없음, 기본 JDK 직렬화) | `products` 캐시는 `ProductResponse` 타입 JSON (`JacksonJsonRedisSerializer`, Boot의 `JsonMapper`) | JDK 직렬화는 `Serializable`이 필요하고(data class는 아님) 사람이 읽을 수 없음. `@class` 타입 정보를 넣는 범용 직렬화보다 역직렬화 대상이 제한돼 안전 |
| 13.02 Redis 장애 | (언급 없음) | 읽기 실패는 `CacheErrorHandler`가 로그만 남기고 DB 조회, 쓰기(저장·삭제)는 `immediateWrites` + `ErrorLoggingCacheWriter`가 로그만. Redis 타임아웃 500ms, `/actuator/health`에서 Redis 제외 | 캐시는 부가 기능. 기본 동작은 조회까지 실패시키고, health에 넣으면 Redis 장애로 product가 Consul에서 빠짐. Spring Data Redis 4는 기본으로 쓰기를 비동기로 보내 실패를 조용히 버림 |
| 13.02 Redis 설정 위치 | `application.yml`에 `localhost:6379` | `config-repo/product-service.yml`(`REDIS_HOST`), docker-compose에 `redis:8-alpine`(저장 안 함, 128MB LRU) | 다른 설정과 같은 중앙 설정. 캐시라 디스크 저장 불필요 |
| 13.02 kotlin-spring 버전 | `1.9.24` | `2.4.21` (처음부터 사용) | 프로젝트 Kotlin 버전과 같게. 프록시 여부를 테스트로 확인 (`AopUtils.isCglibProxy`) |
| 13.03 캐시 기본 설정 | `cacheDefaults` JSON + TTL 5분, 캐시별로 `products` 10분·`hot-items` 1분 | 기본 TTL 5분·null 저장 안 함은 `spring.cache.redis.*`, `products`만 등록(10분, `ProductResponse` JSON)하고 나머지 이름은 만들지 않음(`disableCreateOnMissingCache`). `hot-items`는 없음 | 인기 상품 기능이 없음. 등록 안 한 캐시가 기본(JDK) 직렬화로 조용히 생기지 않고 바로 오류 |
| 13.03 JSON 직렬화 방식 | `GenericJackson2JsonRedisSerializer` + `activateDefaultTyping(allowIfBaseType(Any), EVERYTHING)` | 캐시마다 타입을 고정한 `JacksonJsonRedisSerializer<ProductResponse>` (Jackson 3) | 모든 타입을 허용하는 default typing은 Redis 값에 적힌 아무 클래스나 역직렬화해 가젯 공격 위험이 있음. Jackson 2 API는 Boot 4에서 쓰지 않음 |
| 13.03 세션 캐시 | gateway에 Spring Session Redis(`@EnableRedisWebSession`)로 로그인 세션 공유 | 적용 안 함 | gateway는 04.03부터 JWT 무상태 인증이라 세션을 쓰는 코드가 없음. 인스턴스가 늘어도 토큰만으로 인증되므로, 세션을 붙이면 SESSION 쿠키와 매 요청의 Redis 의존만 생김 |
| 13.05 `@CacheEvict` | CDC로 무효화하면 필요 없음 (삭제) | 유지: 앱 자신의 변경은 커밋 직후 `@CacheEvict`로, CDC는 한 번 더 | CDC는 커밋보다 늦게 도착(실측 약 0.6초)해, 관리자가 수정 직후 조회하거나 order가 판매 중지 직후 확인하면 옛 값이 보임. CDC는 앱 밖 변경(DB 직접 수정)과 지운 직후 옛 값이 다시 채워지는 경쟁 상태를 잡는 안전망 |
| 13.05 CDC 커넥터 | 토픽 `db.product-service.products`, 전체 행 | 커넥터 `product-cache`: 토픽 `cdc.product.public.products`, 열은 `id`만(`column.include.list`), INSERT·TRUNCATE 제외(`skipped.operations=c,t`), 스냅숏 없음(`no_data`), 키·값은 스키마 없는 JSON. 복제 슬롯·publication은 `product_cache`로 outbox와 따로 | 무효화에는 ID만 필요. 새 상품은 캐시에 없으므로 INSERT는 지울 것이 없음 |
| 13.05 이벤트 파싱 | 값의 `payload.after.id` / `before.id` (Jackson 2 `ObjectMapper`, DTO 3개) | Kafka 키 `{"id":N}`만 읽음 (Debezium 키 = 기본 키) | 삭제·수정 모두 키에 ID가 있고, 값 구조(스키마 포함 여부)에 영향받지 않음 |
| 17.01 JSON 인코더 | `logstash-logback-encoder` 의존성 + `logback-spring.xml`(`LogstashEncoder`, 프로파일별 appender) | 라이브러리·XML 없이 Spring Boot 내장 구조화된 로깅 `logging.structured.format.console=ecs` | Boot 3.4부터 ECS·Logstash·GELF JSON을 기본 제공. 설정 한 줄(환경 변수)로 끝나고 서비스 7개에 같은 XML을 복사하지 않아도 됨 |
| 17.01 JSON 형식 | Logstash 형식 (`@timestamp`, `level`, `logger_name`, …) | Elastic Common Schema 8.11 (`log.level`, `log.logger`, `service.name`·`service.version`·`service.environment`, `process.thread.name`) | Elasticsearch·Kibana(17.02~)가 바로 이해하는 표준 필드. 서비스 이름·버전·환경이 줄마다 붙어 여러 서비스 로그를 모아도 구분됨 |
| 17.01 키-값 필드 | `StructuredArguments.kv("orderId", id)` (logstash 전용) | SLF4J 2 fluent API `log.atInfo().addKeyValue("orderId", id).log(...)`. 메시지는 사람이 읽는 문장 그대로 두고 필드를 덧붙임 | 표준 SLF4J API라 인코더에 묶이지 않음. Boot의 ECS·Logstash 포맷터 모두 키-값 쌍을 JSON 최상위 필드로 출력 |
| 17.01 적용 범위 | 프로파일(`prod`)로 JSON/텍스트 전환 | docker-compose의 환경 변수(`LOGGING_STRUCTURED_FORMAT_CONSOLE`)로만 JSON. IDE·`bootRun`·테스트는 텍스트 그대로 | 로그 수집기가 읽는 곳(컨테이너 stdout)만 JSON이면 됨. dev 프로파일로 띄운 compose에서도 JSON을 확인할 수 있음 |
| 17.01 MDC·traceId | MDC에 `traceId` 넣는 필터 | 17.04에서 Micrometer Tracing으로 (아래) | ECS 포맷터가 MDC를 필드로 출력하므로 로깅 쪽 코드 변경 없음 |
| 17.03 배포 | 쿠버네티스에 Helm 차트 3개 (Elasticsearch·Kibana 8.5.1, Fluentd DaemonSet) | docker-compose `logging` 프로파일 (Elasticsearch·Kibana 9.5.7, Fluent Bit 5.2.1), `make up-logging`으로 따로 기동 | 쿠버네티스를 쓰지 않음. EFK가 메모리를 약 2GB 더 써서 Docker 8GB에서 항상 띄우면 빠듯함 → 필요할 때만 |
| 17.02·17.03 수집기 | Fluentd (Ruby, DaemonSet) | Fluent Bit (C, 메모리 약 10MB) 한 컨테이너가 `/var/lib/docker/containers/*/*-json.log`를 tail | 같은 Fluentd 계열(CNCF)의 경량 버전. 노드의 컨테이너 로그 파일을 읽는 방식은 DaemonSet과 같고, 서비스 쪽 변경(로깅 드라이버 등)이 없음 |
| 17.03 수집 대상 | 모든 컨테이너 로그 | ECS JSON 줄만 (`ecs.version`이 있는 것). Kafka·Postgres·Kibana 등 텍스트 로그는 버림 | 검색할 필드가 있는 우리 서비스 로그만 저장. 텍스트 로그는 `docker compose logs`로 |
| 17.03 인덱스 | (values 파일에 맡김. 보통 `fluentd-YYYY.MM.DD` 일별 인덱스) | 데이터 스트림 `logs-msa-default` (Elasticsearch 내장 `logs` 템플릿: ECS 매핑, LogsDB 압축, 수명 주기 관리) | `logs-*-*` 이름만 맞추면 템플릿·매핑을 따로 만들 필요 없음. `orderId`·`latencyMs`는 숫자로 매핑돼 범위 검색 가능 |
| 17.03 보안·자원 | (차트 기본값: 인증·TLS 켬) | Elasticsearch 보안 끔(개발용), 힙 512MB, Kibana Node 힙 768MB | 로컬 학습용. 운영에서는 인증·TLS 필수 |
| 17.03 Kibana 준비 | 화면에서 인덱스 패턴 직접 생성 | `logging/setup-kibana.sh`가 API로 데이터 뷰 `MSA 로그`(`logs-msa-*`)를 만들고 기본값으로 지정 | `make up-logging` 직후 바로 Discover에서 검색 |
| 17.04 상관관계 ID | 게이트웨이 `CorrelationIdFilter`가 UUID로 `X-Correlation-ID` 생성, 서비스마다 `MdcFilter`가 `MDC.put("traceId")`·`MDC.clear()`, Feign·WebClient 인터셉터로 헤더 전달 | Micrometer Tracing + OpenTelemetry 브리지 (`spring-boot-micrometer-tracing-opentelemetry`). 필터·인터셉터 코드 없이 서버·WebClient·Gateway·Kafka 관측이 traceId·spanId를 만들어 MDC에 넣고 W3C `traceparent` 헤더로 넘김 | 수동 MDC는 ThreadLocal이라 리액터(gateway·member)·WebClient·코루틴(`Dispatchers.IO`)에서 스레드가 바뀌면 빠지거나 다른 요청 값이 남음. 표준 헤더라 19장 분산 추적(Zipkin 등)에 그대로 이어짐 |
| 17.04 클라이언트 응답 | (없음) | gateway가 응답 헤더 `X-Trace-Id`로 traceId를 돌려줌. 클라이언트가 `traceparent`를 보내면 그 traceId를 이어감 | 사용자 문의 때 이 값 하나로 Kibana 검색 (책의 "송장 번호") |
| 17.04 비동기 SAGA | (언급 없음. HTTP 헤더만) | 아웃박스 행에 `traceparent` 컬럼(order V6·payment V3·product V4) → Debezium `table.fields.additional.placement`로 Kafka 헤더 → `@KafkaListener` 관측(`spring.kafka.listener.observation-enabled`)이 이어받음 | 주문 이후 결제·재고·배송은 HTTP가 아니라 아웃박스 → Debezium → Kafka. KafkaTemplate이라면 Spring Kafka가 헤더를 붙여 주지만 Debezium이 보내므로 직접 저장 |
| 17.04 백그라운드 코루틴 | - | 감사 로그 `launch`에 `PropagationContextElement()` | `launch`는 다른 스레드에서 실행돼 MDC가 따라가지 않음. 시작 시점의 추적 컨텍스트를 잡아 두었다 되살림 |
| 17.04 샘플링 | - | `management.tracing.sampling.probability: 1.0` (기본 0.1), 내보내기 없음 | 지금은 로그 상관관계만 쓰므로 비용이 없음. 19장에서 수집기 연결 시 조정 |
| 18.02 비즈니스 메트릭 이름 | `orders.created.total` | `orders.placed` → `orders_placed_total` | Prometheus Java 클라이언트 1.x가 `_created`를 OpenMetrics 예약 접미사(카운터 생성 시각)로 보고 떼어 냄. `orders.created`로 만들면 `orders_total`로 나옴 (실측) |
| 18.02 세는 시점 | `save` 직후 `increment()` | 트랜잭션 커밋 뒤 (`TransactionTemplate`이 돌아온 다음) | save 뒤에 롤백되면 없는 주문까지 셈. 검증 실패(400·409)도 세지 않음 |
| 18.02 노출 설정 | `application.yml`의 `include: health, info, prometheus` | config-repo 공통 `application.yml`·`application-dev.yml`·`order-service-dev.yml` 세 곳 모두에 `prometheus` 추가 | 프로파일별 노출 목록이 공통 값을 덮어쓰므로(dev는 refresh·busrefresh, order dev는 circuitbreakers 추가) 각각에 넣어야 함 |
| 18.02 Kafka 컨슈머 메트릭 | 자동 | shipping은 컨슈머·DLT 프로듀서 팩토리를 직접 만들므로 Boot의 `DefaultKafkaConsumerFactoryCustomizer`·`DefaultKafkaProducerFactoryCustomizer`를 적용 | Boot가 만든 팩토리에만 메트릭 리스너가 붙음. 안 하면 shipping의 `kafka_consumer_*`(랙 포함)가 빠짐 |
| 13.05 오류 처리 | 모든 예외를 잡아 로그 | 키에 ID가 없으면 건너뜀, Redis 오류는 `ErrorLoggingCacheWriter`가 로그만 (놓치면 TTL), 그 밖은 공통 재시도 후 `.dlt` | 13.02와 같은 기준 |
| 12.03 member 테스트 | - | MockMvc → `WebTestClient`, 서비스 단위 테스트는 그대로 (Kotest 테스트 블록이 코루틴이라 suspend 함수를 바로 호출) | MockMvc는 서블릿 전용 |
| 12.04 역할 저장 | (언급 없음. 책의 `Member`에는 역할이 없음) | `member_roles` 테이블 → `members.roles VARCHAR(20)[]` 배열 컬럼 (V4가 기존 역할을 옮기고 테이블 삭제) | R2DBC는 `@ElementCollection` 같은 컬렉션 테이블·연관관계를 매핑하지 않음. 회원 한 행에 역할을 같이 두면 조회 한 번으로 끝남 |
| 12.04 Flyway | (언급 없음) | 앱은 `spring.r2dbc.url`(R2DBC), Flyway만 `spring.flyway.url`(JDBC)로 기동 시 마이그레이션 | Flyway는 JDBC 전용. R2DBC `ConnectionFactory`가 있으면 Boot가 `DataSource`를 만들지 않으므로 Flyway에 JDBC URL을 따로 줌 |
| 12.04 트랜잭션 | (언급 없음) | 12.03의 `BlockingTransactions` 삭제, `join`에 `@Transactional` (suspend 함수) | R2DBC의 리액티브 트랜잭션은 스레드가 아니라 코루틴(Reactor) 컨텍스트를 따라가므로 suspend 함수에 그대로 쓸 수 있음 |
| 12.04 동시 가입 | (언급 없음) | 중복 확인을 둘 다 통과해도 이메일 유니크 제약 위반(`DuplicateKeyException`)을 409로 바꿈 | 트랜잭션만으로는 동시 가입을 막지 못함 (READ COMMITTED) |
| 12.04 엔티티 | `@Table`·`@Id` (`data class`) | 일반 `class` + `BaseEntity`의 `@CreatedDate`/`@LastModifiedDate` + `@EnableR2dbcAuditing`, 404는 `MemberNotFoundException` | 기존 Auditing(`createdAt`) 유지. JPA가 빠져 `EntityNotFoundException`(jakarta.persistence)을 쓸 수 없음 |
| 컨트롤러 | "분리할 수도 있다" | `OrderCommandController`(POST·PATCH) / `OrderQueryController`(GET)로 분리 | 같은 경로(`/api/v1/orders`), 메서드로 역할 구분 |
| 이벤트 클래스 위치 | 공통 모듈 또는 각 서비스 | 구독하는 서비스(`shipping/event/OrderPaidEvent`)에 필요한 필드만 정의 | 서비스 간 공유 라이브러리 결합을 피함 (JSON으로 주고받음) |
| DB 공통 설정 | 서비스마다 반복 | JPA·Flyway 설정은 `application.yml`, prod DB 접속 정보(`${DB_URL}` 등)는 `application-prod.yml`에 한 번만 | DB를 쓰는 서비스가 5개로 늘어 중복 제거 |

## 로그 (구조화된 로깅, 17.01)

docker-compose로 띄운 서비스는 콘솔에 한 줄 JSON([Elastic Common Schema](https://www.elastic.co/guide/en/ecs/current/index.html))을 씁니다. 설정은 서비스마다 환경 변수 두 개뿐이고(`LOGGING_STRUCTURED_FORMAT_CONSOLE: ecs`, `LOGGING_STRUCTURED_ECS_SERVICE_ENVIRONMENT`), IDE·Gradle 실행과 테스트는 지금처럼 텍스트로 나옵니다.

```json
{"@timestamp":"2026-12-06T13:33:10.12Z","log":{"level":"INFO","logger":"com.example.payment.service.PaymentService"},
 "process":{"pid":1,"thread":{"name":"..."}},"service":{"name":"payment-service","version":"0.0.1-SNAPSHOT","environment":"dev"},
 "message":"Payment approved for orderId: 5","orderId":5,"memberId":3,"amount":1,"ecs":{"version":"8.11"}}
```

주요 비즈니스 로그는 메시지와 별도로 키-값 필드를 붙입니다 (`log.atInfo().addKeyValue("orderId", id).log(...)`).

| 서비스 | 로그 | 필드 |
|---|---|---|
| gateway | `GlobalLoggingFilter` 응답 | `requestId`, `method`, `path`, `status`, `latencyMs` |
| order | 감사 로그 `ORDER_CREATED` | `action`, `orderId`, `memberId`, `amount` |
| order | SAGA 확정·보상 (`OrderSagaConsumer`, `OrderCompensationConsumer`) | `orderId`, `reason` |
| payment | 결제 승인·거절·환불 | `orderId`, `memberId`, `amount`, `reason` |
| product | 재고 차감·실패, CDC 캐시 무효화 | `orderId`, `productIds`, `reason`, `productId` |
| shipping | 배송 생성 | `orderId`, `memberId` |

```bash
# 주문 하나가 서비스들을 거친 흔적 (jq로 필드 검색)
docker compose logs --no-log-prefix order payment product shipping \
  | grep '^{' | jq -sc 'map(select(.orderId == 5)) | sort_by(."@timestamp")[] | {svc: .service.name, message}'
# → order-service  [Audit] Action: ORDER_CREATED ...
#   payment-service Payment approved for orderId: 5
#   product-service Stock decreased for orderId: 5
#   order-service  StockDecreasedEvent received. Confirming order for orderId: 5
#   shipping-service Shipment created for orderId: 5

# 게이트웨이에서 느린 요청(500ms 이상)만
docker compose logs --no-log-prefix gateway | grep '^{' | jq -c 'select(.latencyMs >= 500) | {method, path, status, latencyMs}'

# 경고 이상만
docker compose logs --no-log-prefix product | grep '^{' | jq -c 'select(.log.level == "WARN" or .log.level == "ERROR")'
```

### 로그 상관관계: traceId (17.04)

모든 서비스 로그에 `traceId`(요청 하나 = 32자 16진수)와 `spanId`(서비스·단계마다 16자)가 붙습니다. Micrometer Tracing이 MDC에 넣고, ECS 포맷터가 JSON 필드로 씁니다. 로그 코드는 그대로입니다.

```
클라이언트 ─▶ gateway ──traceparent──▶ order ─▶ outbox.traceparent ─▶ Debezium ─▶ Kafka 헤더 traceparent
                │ 응답 X-Trace-Id                                                      ▼
                ◀──────────────                    payment ─▶ outbox ─▶ … ─▶ product ─▶ … ─▶ order ─▶ … ─▶ shipping
```

- HTTP: Spring의 서버·WebClient·Gateway 관측이 W3C `traceparent` 헤더를 읽고 씁니다 (gateway → 각 서비스, order → product).
- Kafka: 아웃박스에 `traceparent`를 같이 저장하고(`Outbox.put`), Debezium이 Kafka 헤더로 싣습니다. 받는 쪽 `@KafkaListener`가 같은 traceId로 처리하고, 그 안에서 쓴 아웃박스에도 같은 traceId가 들어가 SAGA 끝까지 이어집니다.
- 스레드 전환: `spring.reactor.context-propagation: auto`(리액터·suspend 컨트롤러), 백그라운드 `launch`는 `PropagationContextElement()`.
- 설정: config-repo `application.yml`의 `management.tracing.*`, `spring.kafka.listener.observation-enabled`, `spring.reactor.context-propagation`.

```bash
# 응답 헤더의 traceId 로 주문 하나의 전 과정 (결제 → 재고 → 확정 → 배송, 실패 시 보상까지)
TRACE=$(curl -s -D - -o /dev/null -X POST $G/api/v1/orders -H "$J" -H "Authorization: Bearer $TOKEN" -d '{...}' \
  | awk 'tolower($1)=="x-trace-id:" {print $2}' | tr -d '\r')
docker compose logs --no-log-prefix gateway order payment product shipping | grep '^{' \
  | jq -sc --arg t "$TRACE" 'map(select(.traceId == $t)) | sort_by(."@timestamp")[] | {svc: .service.name, message}'
# → gateway-service  >>>>> [Global Filter] Request: ... POST /api/v1/orders
#   order-service    [Audit] Action: ORDER_CREATED ...
#   gateway-service  <<<<< [Global Filter] Response: ... 201 CREATED
#   payment-service  OrderCreatedEvent received. Starting payment for orderId: 3
#   payment-service  Payment approved for orderId: 3
#   product-service  Stock decreased for orderId: 3
#   order-service    StockDecreasedEvent received. Confirming order for orderId: 3
#   shipping-service Shipment created for orderId: 3
```

Kibana에서는 `traceId: <값>`. 주문이 만들어지기 전 게이트웨이 로그(401·409 등)도 같은 traceId로 묶이므로 `orderId`가 없는 실패 요청도 찾을 수 있습니다.

### 메트릭: Prometheus 형식 노출 (18.02)

모든 서비스(gateway·member·product·order·payment·shipping)가 `GET /actuator/prometheus`로 Micrometer 메트릭을 Prometheus 텍스트 형식으로 내놓습니다. 의존성 `io.micrometer:micrometer-registry-prometheus` 하나와 노출 설정만으로 아래 메트릭이 생기고, 모두 공통 레이블 `application="{서비스명}"`이 붙습니다(`management.metrics.tags.application`).

| 메트릭 | 내용 |
|---|---|
| `jvm_memory_used_bytes`, `jvm_gc_pause_seconds`, `jvm_threads_live_threads` | JVM 힙·GC 멈춤·스레드 |
| `system_cpu_usage`, `process_cpu_usage` | CPU |
| `http_server_requests_seconds_{count,sum,max}` | API별 요청 수·지연 시간 (`uri`·`method`·`status`·`outcome` 레이블) |
| `kafka_consumer_fetch_manager_records_lag_max` | 컨슈머 랙 (SAGA 리스너가 뒤처지는지) |
| `resilience4j_circuitbreaker_state` (order) | 서킷 브레이커 상태 |
| `orders_placed_total` (order) | 커밋된 주문 수 (비즈니스 메트릭, `OrderService`) |

```bash
curl -s localhost:8083/actuator/prometheus | grep -E '^orders_placed_total|^http_server_requests_seconds_count.*uri="/api/v1/orders"'
# orders_placed_total{application="order-service"} 3.0
# http_server_requests_seconds_count{application="order-service",error="none",exception="none",method="POST",outcome="SUCCESS",status="201",uri="/api/v1/orders"} 3

curl -s localhost:8084/actuator/prometheus | grep '^kafka_consumer_fetch_manager_records_lag_max'
```

- 수집(Prometheus 서버)과 대시보드(Grafana)는 18.03에서 붙입니다. 여기서는 각 서비스가 "물어보면 대답할 자료"만 준비합니다.
- 게이트웨이의 `/actuator/prometheus`도 8080에서 인증 없이 열려 있습니다(라우트가 아닌 게이트웨이 자신의 엔드포인트). 운영에서는 `management.server.port`로 관리 포트를 분리해 외부에 열지 않습니다.

### 중앙 로그 검색: EFK (17.03)

서비스가 여러 개라 `docker compose logs`로는 주문 하나를 따라가기 번거롭습니다. 로그를 한곳(Elasticsearch)에 모아 Kibana에서 검색합니다.

```
서비스 stdout (ECS JSON) → Docker json-file 로그 파일 → Fluent Bit (tail, ECS 줄만) → Elasticsearch (logs-msa-default) → Kibana :5601
```

```bash
make up          # 서비스 스택 (먼저 또는 나중에 켜도 됨: Fluent Bit 이 쌓여 있던 로그부터 읽음)
make up-logging  # Elasticsearch + Fluent Bit + Kibana, 데이터 뷰 등록
```

- 설정: [`logging/fluent-bit.yaml`](logging/fluent-bit.yaml) (수집·필터·전송), [`logging/parsers.yaml`](logging/parsers.yaml), [`logging/setup-kibana.sh`](logging/setup-kibana.sh)
- Fluent Bit은 어디까지 읽었는지 볼륨(`fluent-bit-state`)에 기록하므로 재시작해도 같은 로그를 다시 보내지 않습니다. Elasticsearch가 늦게 떠도 파일 버퍼에 쌓아 두었다 보냅니다.
- 메모리: Elasticsearch 약 1GB, Kibana 약 0.9GB, Fluent Bit 약 10MB. 다 쓰면 `make down-logging`.

Kibana Discover(http://localhost:5601/app/discover, 데이터 뷰 `MSA 로그`)의 검색창(KQL) 예:

| 검색 | 의미 |
|---|---|
| `traceId: 0f925f2dfd7fa0c7514203f2d49eafdc` | 요청 하나(응답 헤더 `X-Trace-Id`)가 거친 모든 서비스의 로그 (17.04) |
| `orderId: 6` | 주문 6이 order → payment → product → order → shipping을 거친 로그 (시간순) |
| `service.name: gateway-service and latencyMs >= 500` | 게이트웨이에서 500ms 넘게 걸린 요청 |
| `log.level: (WARN or ERROR)` | 경고·에러만 |
| `service.name: payment-service and reason: *` | 결제 거절·실패 (사유 필드가 있는 로그) |

Elasticsearch에 직접 물어볼 수도 있습니다.

```bash
curl -s 'localhost:9200/logs-msa-*/_search' -H 'Content-Type: application/json' -d '{
  "query": {"term": {"orderId": 6}}, "sort": [{"@timestamp": "asc"}],
  "_source": ["@timestamp", "service.name", "message"]}' | jq -c '.hits.hits[]._source'

# 서비스별 로그 수
curl -s 'localhost:9200/logs-msa-*/_search' -H 'Content-Type: application/json' \
  -d '{"size":0,"aggs":{"svc":{"terms":{"field":"service.name"}}}}' | jq -c '.aggregations.svc.buckets'
```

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
├── member-service.yml         # member 전용: 포트, DB(R2DBC + Flyway용 JDBC), JWT 만료, 관리자 계정(빈 값)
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

- `ConfigServerTest`: 서비스별로 전용 + 공통 설정을 우선순위대로 돌려주는지, 플레이스홀더를 그대로 두는지, 전용 파일이 없는 서비스는 공통 설정만 받는지, 프로파일별 4개 파일 우선순위, prod(기본값 없음·refresh 닫힘)·dev(관리자 계정·refresh 열림) 설정, 이커머스 서비스별 DB 기본 주소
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
| `product-service-route` | `/api/v1/products/**`, `/api/v1/admin/products/**` | `lb://product-service` |
| `order-service-route` | `/api/v1/orders/**`, `/api/v1/admin/orders/**` | `lb://order-service` |
| `payment-service-route` | `/api/v1/payments/**`, `/api/v1/admin/payments/**` | `lb://payment-service` |
| `shipping-service-route` | `/api/v1/shipments/**`, `/api/v1/admin/shipments/**` | `lb://shipping-service` |
| `{서비스}-api-docs-route` | `/{member\|product\|order\|payment\|shipping}/v3/api-docs` | 각 서비스의 `/v3/api-docs` (`RewritePath`) |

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
| 라우트 `metadata` | `*-api-docs-route` | 응답 10초 / 연결 2초 | 라우트별로 글로벌 값 재정의 |
| `Retry` 필터 | 모든 라우트 (`default-filters`) | 최대 3회, 100→200→400ms 백오프 (최대 500ms) | **GET만**, 502/503/504·연결 오류·타임아웃일 때 재시도 |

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
| 글로벌 필터 | 모든 라우트 | `GlobalLoggingFilter` (`@Component`) | 요청 ID·메서드·경로와 응답 상태·처리 시간(ms) 로깅, 응답 헤더 `X-Trace-Id` (17.04) |
| 기본 필터 (`default-filters`) | 모든 라우트 | `AuthenticationFilter` (`AbstractGatewayFilterFactory`) | JWT 검증(실패 401) → 역할 검사(실패 403) → `X-Member-Id` 추가 |
| 기본 필터 (`default-filters`) | 모든 라우트 | `AddRequestHeader` (정식 표기) | 서비스로 가는 요청에 `X-Request-Source: gateway-service` 추가 |
| 기본 필터 (`default-filters`) | 모든 라우트 | `AddResponseHeader=...` (축약 표기) | 클라이언트 응답에 `X-Response-Source: gateway-service` 추가 |

```bash
curl -i http://localhost:8080/api/v1/members/1   # 응답 헤더에 X-Response-Source 확인
make logs s=gateway                              # [Global Filter] 로그 확인
```

### 참고

- 서비스가 5개로 늘면서 라우트마다 반복되던 `AddRequestHeader`·`AddResponseHeader`·`Retry`를 `default-filters`로 옮겼습니다. 라우트별로 다르게 하려면 라우트의 `filters`에 다시 적습니다.
- 최신 Spring Cloud Gateway에서는 라우트 설정 키가 `spring.cloud.gateway.server.webflux.routes`입니다. (책의 `spring.cloud.gateway.routes`에서 변경됨)

### 로컬 실행 / 테스트

```bash
cd gateway
docker compose up -d consul kafka config-service   # 서비스 디스커버리 + Bus + 중앙 설정
./gradlew bootRun   # member가 Consul에 등록되어 있어야 함
./gradlew test      # Consul 없이, MockWebServer로 member를 대체해 라우팅 검증
```

- 테스트는 Kotest `DescribeSpec` + `WebTestClient`로 작성합니다.
  - `GatewayRoutingTest`: 경로가 맞는 요청이 member·product·order·payment·shipping으로 그대로 전달되는지, 상품 조회는 토큰 없이 통과하는지, 필터가 요청/응답 헤더를 추가하는지, 라우트가 없는 경로가 404인지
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
├── MemberApplication.kt   # @EnableR2dbcAuditing
├── api/                   # suspend Controller, DTO(+변환 확장 함수), 예외 처리
├── auth/                  # JwtProvider(JWT 발급, roles 클레임), PasswordEncoder(BCrypt), AdminInitializer(관리자 생성)
├── config/                # OpenAPI 설정 (Bearer 인증 스키마)
├── service/               # 비즈니스 로직 (가입, 로그인, 조회), suspend 함수
└── domain/                # BaseEntity, Member(@Table), Role, MemberRepository(CoroutineCrudRepository)
member/src/main/resources/db/migration   # Flyway 마이그레이션 SQL
```

### WebFlux + 코루틴 (12.03)

member는 Spring MVC(Tomcat, 요청당 스레드) 대신 **WebFlux(Netty, 적은 수의 이벤트 루프 스레드)** 위에서 돕니다. 컨트롤러·서비스는 `Mono`/`Flux` 대신 `suspend` 함수로 씁니다. Spring이 suspend 함수를 리액티브 파이프라인에 연결해 주므로 코드는 블로킹 버전과 거의 같습니다.

```kotlin
@PostMapping("/join")
suspend fun join(@RequestBody request: JoinMemberRequest): MemberResponse = memberService.join(request)

@Transactional
suspend fun join(request: JoinMemberRequest): MemberResponse {
    if (memberRepository.findByEmail(request.email) != null) throw duplicateEmail(request.email)       // R2DBC: 논블로킹
    val hashed = withContext(Dispatchers.Default) { passwordEncoder.encode(request.password)!! }      // CPU 작업
    return memberRepository.save(request.toEntity(hashed)).toResponse()
}
```

- 이벤트 루프 스레드는 몇 개뿐이라, 거기서 스레드를 붙잡는 일을 하면 그동안 모든 요청이 멈춥니다.
  - DB: 12.04부터 R2DBC(아래)라 쿼리를 기다리는 동안 스레드를 놓습니다. (12.03에서는 블로킹 JPA를 `Dispatchers.IO`로 옮기는 `BlockingTransactions`를 썼음)
  - BCrypt: `Dispatchers.Default` (CPU 작업용, 코어 수만큼)
- 관리자 계정 생성(`AdminInitializer`)은 기동 시 한 번 도는 `ApplicationRunner`라 `runBlocking`으로 suspend 리포지토리를 부릅니다.
- 예외 처리(`@RestControllerAdvice` + `ProblemDetail`), 헤더 누락 400, OpenAPI(springdoc webflux)는 전과 같습니다.

```bash
make logs s=member   # → Netty started on port 8080 (http)   (전: Tomcat started on port 8080)
```

### R2DBC (12.04)

JDBC는 쿼리 결과가 올 때까지 스레드를 붙잡는 블로킹 API입니다. member는 JPA 대신 **Spring Data R2DBC**(논블로킹 드라이버 `r2dbc-postgresql`)로 DB에 접근합니다.

```kotlin
@Table("members")
class Member(val email: String, …, val roles: Set<Role> = setOf(Role.USER)) : BaseEntity() {
    @Id var id: Long? = null; private set   // null 이면 INSERT, 저장 후 DB 가 생성한 값
}

interface MemberRepository : CoroutineCrudRepository<Member, Long> {
    suspend fun findByEmail(email: String): Member?   // 한 건: suspend
    fun findAllByOrderById(): Flow<Member>            // 여러 건: Flow
}
```

- `CoroutineCrudRepository`는 `save`·`findById`·`deleteAll` 등이 suspend 함수이고, 없으면 `Optional` 대신 `null`을 돌려줍니다.
- `@Transactional`을 suspend 함수에 그대로 씁니다. (`R2dbcTransactionManager`, 트랜잭션이 코루틴 컨텍스트를 따라감)
- R2DBC는 ORM이 아니라 지연 로딩·변경 감지·연관관계·`@ElementCollection`이 없습니다. 그래서 역할(`member_roles` 테이블)을 `members.roles` 배열 컬럼(`VARCHAR(20)[]` ↔ `Set<Role>`)으로 옮겼습니다. (V4)
- 접속은 두 개입니다. 앱은 `spring.r2dbc.url`(`R2DBC_URL`, 예: `r2dbc:postgresql://member-db:5432/member`), Flyway는 JDBC 전용이라 기동 시 마이그레이션에만 `spring.flyway.url`(`DB_URL`)을 씁니다. `DataSource` 빈은 만들어지지 않습니다.
- 생성·수정 시각은 `@EnableR2dbcAuditing` + `@CreatedDate`/`@LastModifiedDate`로 그대로 채웁니다.

### 로컬 실행 (IDE / Gradle)

DB만 컨테이너로 띄우고 애플리케이션은 로컬에서 실행할 수 있습니다. (기본값이 `localhost:5433`이라 URL은 생략해도 됨)

```bash
docker compose up -d consul kafka config-service member-db
cd member
R2DBC_URL=r2dbc:postgresql://localhost:5433/member DB_URL=jdbc:postgresql://localhost:5433/member ./gradlew bootRun
```

설정은 config-service의 `config-repo/member-service.yml`(+ 공통 `application.yml`)에서 받아옵니다. Config Server 주소는 `CONFIG_SERVER_URI`(기본 `http://localhost:8888`)이며, 설정 안의 플레이스홀더는 환경변수로 바꿀 수 있습니다: DB `R2DBC_URL`(앱), `DB_URL`(Flyway), `DB_USERNAME`, `DB_PASSWORD` / JWT `JWT_SECRET`, `JWT_EXPIRATION`(기본 `PT1H`) / 관리자 `ADMIN_EMAIL`, `ADMIN_PASSWORD`(dev 기본 `admin@example.com`/`admin1234`, prod는 없으면 생성 안 함) / 프로파일 `SPRING_PROFILES_ACTIVE`(기본 `dev`) / Consul `CONSUL_HOST`(기본 `localhost`), `CONSUL_PORT`(기본 `8500`). 기동 시 config-service와 Consul이 떠 있어야 하며, 테스트에서는 둘 다 끄고 `config-repo` 파일을 직접 읽습니다. 스키마는 Flyway가 관리합니다. (member는 JPA가 없어 Hibernate `validate`도 없음)

### DB 마이그레이션 (Flyway)

- 마이그레이션 SQL은 서비스가 소유합니다: `member/src/main/resources/db/migration`
- 애플리케이션 기동 시 Flyway가 미적용 버전을 순서대로 적용하고, 이력은 `flyway_schema_history` 테이블에 남습니다.
- 스키마 변경은 기존 파일을 수정하지 말고 새 버전 파일을 추가합니다. (예: `V2__add_password_to_members.sql`)

| 버전 | 내용 |
|---|---|
| V1 | `members` 테이블 생성 |
| V2 | `password` 컬럼 추가 (BCrypt 해시) |
| V3 | `member_roles` 테이블 생성, 기존 회원에 `USER` 부여 |
| V4 | `members.roles` 배열 컬럼 추가, `member_roles`의 역할을 옮기고 테이블 삭제 (12.04 R2DBC) |
- 이미 적용된 파일을 수정하면 체크섬 불일치로 기동이 실패합니다. 로컬에서 처음부터 다시 만들려면 `make clean && make up`.

### 테스트

Kotest(JUnit5 플랫폼)로 작성하며, Docker가 실행 중이어야 합니다. (통합 테스트가 Testcontainers로 PostgreSQL을 띄움)

```bash
cd member
./gradlew test
```

| 종류 | 클래스 | 스타일 | 방식 |
|---|---|---|---|
| 단위 | `service/MemberServiceTest` | `BehaviorSpec` (Given/When/Then) | MockK `coEvery`/`coVerify`로 suspend `MemberRepository` 대체 (가입·로그인·조회, roles 클레임, 동시 가입 시 유니크 제약 위반 → 409) |
| 단위 | `auth/AdminInitializerTest` | `DescribeSpec` | 관리자 계정 생성/중복 생략/미설정 시 생략 |
| 통합 | `api/MemberControllerTest` | `DescribeSpec` (describe/context/it) | `@SpringBootTest` + `WebTestClient` + PostgreSQL 컨테이너 (리액티브 웹 애플리케이션으로 뜨는지, R2DBC 저장·Auditing, 역할 배열 컬럼 조회, 헤더 없으면 400, 404 `ProblemDetail` 포함) |
| 통합 | `auth/JwtProviderRefreshTest` | `DescribeSpec` | `jwt.expiration`을 바꾸고 리프레시하면 로그인 응답의 `expiresIn`이 3600 → 7200 |

- 서비스·리포지토리가 suspend 함수지만 Kotest의 테스트 블록이 코루틴이라 그대로 호출합니다.
- `@ServiceConnection` PostgreSQL 컨테이너가 R2DBC 접속 정보와 JDBC 접속 정보(Flyway용)를 함께 만듭니다. R2DBC 쪽에는 `testcontainers-r2dbc`가 필요합니다.
- Kotest 전역 설정은 `src/test/kotlin/io/kotest/provided/ProjectConfig.kt`에 있으며, `SpringExtension`이 스펙 생성자에 스프링 빈을 주입합니다.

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

## 이커머스 서비스 (product · order · payment · shipping)

member와 같은 구조(독립 Gradle 프로젝트, `api`/`service`/`domain` 패키지, PostgreSQL + Flyway, Kotest + Testcontainers)로 만든 네 서비스입니다.
다른 서비스의 데이터는 ID로만 참조합니다. (상품 ID, 주문 ID, 회원 ID) 서비스 간 호출은 order → product(06장 Feign → 12.05 WebClient + 코루틴, 재시도·서킷 브레이커·폴백) 하나이고, 이벤트는 order가 `ecommerce.orders.paid`로 발행하고 shipping이 구독해 배송을 만듭니다. (07장 Spring Cloud Stream → 08.04에서 Spring Kafka로 교체) order는 자기 읽기 모델을 위해 생성·상태 변경 이벤트도 발행·구독합니다. (09.04) 나머지는 아직 독립적으로 동작합니다.
서비스 간 연동(주문 시 재고 확인, 결제 완료 → 주문 상태 변경 → 배송 생성 등)은 06장(동기 호출·서킷 브레이커), 07장(이벤트)에서 붙입니다.

```
일반적인 구매 흐름 (배송 생성만 이벤트로 자동, 나머지는 API로 직접 호출)
상품 조회 ─▶ 주문 생성(CREATED) ─▶ 결제 승인(APPROVED) ─▶ 주문 PAID ═(OrderPaidEvent)═▶ 배송 자동 생성(READY)
         ─▶ 발송(SHIPPED, 운송장) ─▶ 주문 SHIPPING ─▶ 배송 완료(DELIVERED) ─▶ 주문 DELIVERED
```

- 고객 API는 회원 ID를 게이트웨이가 넣어 주는 `X-Member-Id` 헤더로 받고, **자기 데이터만** 보입니다. (다른 회원의 주문·결제·배송은 404)
- 헤더 없이 서비스에 직접 호출하면 401, 잘못된 값은 400, 없는 리소스는 404, 상태 전이 위반·중복은 409를 반환합니다. (`GlobalExceptionHandler`)
- 관리자 API(`/api/v1/admin/**`)는 게이트웨이가 `ADMIN` 역할을 검사합니다.

### 이벤트 발행: 트랜잭셔널 아웃박스 + Debezium (11.04)

10장까지는 DB 커밋 후(`AFTER_COMMIT`) `KafkaTemplate`으로 직접 보냈습니다. 커밋과 전송 사이에 앱이 죽거나 브로커가 응답하지 않으면 이벤트가 사라지고, SAGA·읽기 모델·배송이 그 주문에서 멈췄습니다. 이제 앱은 Kafka에 직접 쓰지 않습니다.

```
OrderService / PaymentService / StockService (@Transactional)
  ├─ 비즈니스 데이터 저장 (orders, payments, products …)
  └─ 스프링 이벤트 ─▶ *EventRecorder (@EventListener, 같은 트랜잭션) ─▶ Outbox.put ─▶ outbox 테이블 INSERT
                                    ── 하나의 커밋 (둘 다 저장되거나, 둘 다 없음) ──
PostgreSQL WAL (wal_level=logical) ─▶ connect: Debezium PostgresConnector (pgoutput, 복제 슬롯 <서비스>_outbox)
  ─▶ Outbox Event Router ─▶ 토픽 = outbox.topic, 키 = outbox.aggregate_id(orderId), 값 = outbox.payload, 헤더 eventType·aggregateType
```

| outbox 컬럼 | 예 | Kafka 로 |
|---|---|---|
| `id` (UUID) | `5e8664f5-…` | 헤더 `id` (구독자의 중복 제거에 쓸 수 있음) |
| `aggregate_type` | `Order` | 헤더 `aggregateType` |
| `aggregate_id` | `21` | 키 (같은 주문은 같은 파티션 → 순서 보장) |
| `event_type` | `OrderCreated` | 헤더 `eventType` |
| `topic` | `ecommerce.orders.created` | 토픽 |
| `payload` | `{"orderId":21,…}` | 값 (그대로) |
| `created_at` | | 정리 기준 (7일) |

- **원자성:** 주문이 커밋되면 이벤트도 커밋되어 있고, 롤백되면 둘 다 없습니다. `Outbox.put`은 `Propagation.MANDATORY`라 트랜잭션 밖에서 부르면 예외입니다.
- **최소 한 번 발행:** Debezium은 커밋된 WAL을 읽고, 어디까지 읽었는지(오프셋)를 Kafka에 저장합니다. Connect나 Kafka가 멈춰도 다시 살아나면 멈춘 지점부터 발행합니다. 중복이 생길 수 있으므로 구독자는 모두 멱등합니다(07.05·09.04·10.04·10.05).
- **순서:** 같은 주문의 이벤트는 커밋 순서대로, 같은 키 → 같은 파티션으로 나갑니다. (한 트랜잭션의 `OrderStatusChanged` → `OrderPaid`도 저장 순서대로)
- 구독자는 바뀐 것이 없습니다. 토픽·키·값(JSON)이 전과 같습니다.
- 토픽은 계속 각 서비스가 `NewTopic`으로 만듭니다 (`KafkaTopicConfig`). 커넥터는 `make up`이 서비스 기동(Flyway) 후 등록합니다.
- 대가: Kafka Connect라는 운영할 구성 요소가 늘고, 발행이 수십~수백 ms 늦어집니다. 커넥터가 오래 멈추면 복제 슬롯이 WAL을 붙잡아 DB 디스크가 늘어나므로 `make connectors`로 상태를 확인해야 합니다.

```bash
make connectors     # → order-outbox / payment-outbox / product-outbox / product-cache: RUNNING
make db s=order     # → select event_type, topic, aggregate_id, created_at from outbox order by created_at desc limit 5;
# 메시지 확인 (키·헤더 포함)
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic ecommerce.orders.created --from-beginning --formatter-property print.key=true --formatter-property print.headers=true
# → id:5e86…,eventType:OrderCreated,aggregateType:Order	21	{"orderId":21,…}

# Connect 가 멈춰 있어도 주문은 받고, 다시 살아나면 이어서 처리된다
docker compose stop connect
# (주문 생성 → 주문은 CREATED 로 저장, outbox 에 OrderCreated, 결제는 아직 없음)
docker compose start connect
# → 약 10초 뒤 결제 → 재고 차감 → 주문 PAID → 배송 READY
```

### product (상품)

| Method | Path | 설명 | 인증 |
|---|---|---|---|
| GET | `/api/v1/products?keyword=&page=&size=` | 판매 중 상품 목록 (이름 검색, 페이징, 최신순) | 공개 |
| GET | `/api/v1/products/{productId}` | 상품 상세 (품절 여부 포함) | 공개 |
| GET | `/api/v1/admin/products` | 전체 상품 (판매 중지 포함) | `ADMIN` |
| POST | `/api/v1/admin/products` | 상품 등록 (201) | `ADMIN` |
| PUT | `/api/v1/admin/products/{productId}` | 이름·설명·가격 수정 | `ADMIN` |
| PATCH | `/api/v1/admin/products/{productId}/stock` | 재고 수량 변경 | `ADMIN` |
| PATCH | `/api/v1/admin/products/{productId}/status` | 판매 상태 변경 (`ON_SALE` / `STOPPED`) | `ADMIN` |

- **주문 SAGA 재고 차감 (10.05):** `ecommerce.payments.completed`를 구독(`product-group`)해 주문의 모든 상품 재고를 차감합니다. (`saga/StockSagaConsumer` → `service/StockService`)
  - 상품들을 `SELECT ... FOR UPDATE`(id 순)로 잠그고, **모든 항목을 먼저 확인한 뒤** 한꺼번에 차감합니다. 하나라도 재고 부족·판매 중지·없는 상품이면 아무것도 차감하지 않습니다.
  - 성공 → `ecommerce.stock.decreased` `{orderId, memberId}`, 실패 → `ecommerce.stock.decrease.failed` `{orderId, memberId, reason, orderLines}` (토픽 둘 다 product가 만듦, 파티션 3)
  - 처리 결과를 `stock_deductions`에 같은 트랜잭션으로 기록해, 같은 이벤트가 다시 오면 건너뜁니다. (주문 ID가 기본 키라 동시에 와도 하나만 커밋)
  - 재고 부족은 실패 이벤트로 끝내고(재시도 안 함), DB 장애 같은 예외만 재시도 후 `ecommerce.payments.completed.dlt`

#### 상품 상세 캐시 (Spring Cache + Redis, 13.02)

`GET /api/v1/products/{id}`는 order가 주문마다 부르는 가장 많이 읽히는 API입니다. 결과를 Redis에 캐시합니다.

```kotlin
@Cacheable(PRODUCTS, key = "#productId")          // 캐시에 있으면 메서드를 실행하지 않고 반환 (Redis 키 products::{id})
fun getProduct(productId: Long): ProductResponse

@Transactional
@CacheEvict(PRODUCTS, key = "#productId")         // 바뀐 상품은 캐시에서 지움 → 다음 조회가 DB 에서 다시 채움
fun changeStock(productId: Long, request: ChangeStockRequest): ProductResponse
```

- 서비스 코드는 Spring Cache 어노테이션만 알고 Redis를 모릅니다. 구현체(`spring.cache.type: redis`)·직렬화·TTL은 `config/CacheConfig`와 설정에 있습니다.
- 무효화: 정보 수정·재고 변경·상태 변경은 `@CacheEvict`, SAGA 재고 차감은 여러 상품이라 `CacheManager`로 직접 지웁니다. 삭제는 **DB 커밋 뒤**에 합니다. (`transactionAware`, 롤백되면 지우지 않음) 놓쳐도 TTL 10분(`cache.ttl.products`) 뒤에는 DB 값이 됩니다.
- 값은 사람이 읽을 수 있는 JSON입니다. 없는 상품(404)은 캐시하지 않습니다.
- **이벤트 기반 무효화 (13.05):** Debezium 커넥터 `product-cache`가 `products` 테이블의 커밋된 변경(UPDATE·DELETE)을 WAL에서 읽어 `cdc.product.public.products`로 보냅니다. `cache/CacheInvalidationConsumer`(그룹 `product-cache-invalidator`)가 키 `{"id":N}`로 `products::N`을 지웁니다. 누가 바꿨든(앱·DBA의 SQL·배치) DB가 기준입니다. 앱 자신의 변경은 `@CacheEvict`가 먼저 지우고, CDC는 한 번 더 지우는 안전망입니다.

```
products UPDATE/DELETE ─ 커밋 ─▶ WAL ─▶ Debezium(product-cache) ─▶ cdc.product.public.products ─▶ CacheInvalidationConsumer ─▶ Redis DEL products::{id}
```

```bash
docker compose exec product-db psql -U product -d product -c "UPDATE products SET price = 45000 WHERE id = 1"
make logs s=product   # → Cache invalidated by CDC: products::1   (실측: 커밋 후 약 0.6초)
```

- 기본값(13.03): 모든 캐시는 `spring.cache.redis.*`(TTL 5분, null 저장 안 함)를 바탕으로 캐시별 설정을 덧붙입니다. `products`는 TTL 10분 + `ProductResponse` JSON이고, `CacheConfig`에 등록하지 않은 캐시 이름은 만들지 않습니다. (`@Cacheable("오타")`는 기본 직렬화 캐시가 조용히 생기는 대신 바로 오류)
- **코틀린 함정:** `@Cacheable`은 스프링이 만든 프록시가 메서드 호출을 가로채 동작합니다. 코틀린 클래스·메서드는 기본이 `final`이라 프록시가 오버라이드할 수 없어 어노테이션이 조용히 무시됩니다. 이 프로젝트는 처음부터 `kotlin("plugin.spring")`(all-open)을 써서 `@Service` 등이 붙은 클래스를 `open`으로 컴파일합니다. (`ProductCacheTest`가 CGLIB 프록시인지 확인) 같은 클래스 안에서 부르는 호출(`this.getProduct`)은 프록시를 거치지 않아 캐시되지 않습니다.
- Redis는 부가 기능입니다. Redis가 죽어도 상품 API는 DB로 응답합니다. (실측: 조회 약 1초 = 읽기·쓰기 타임아웃 500ms씩, 오류는 로그) `/actuator/health`에도 넣지 않습니다.

```bash
curl -s localhost:8080/api/v1/products/1 > /dev/null          # 첫 조회: 로그 "Cache miss → loading product 1 from DB"
docker compose exec redis redis-cli GET products::1           # {"id":1,"name":...,"stockQuantity":...}
docker compose exec redis redis-cli TTL products::1           # 600 이하 (10분)
curl -s localhost:8080/api/v1/products/1 > /dev/null          # 두 번째: DB 조회 로그 없음
```

### order (주문)

| Method | Path | 설명 | 인증 |
|---|---|---|---|
| POST | `/api/v1/orders` | 주문 생성 (상품 ID·상품명·단가·수량, 받는 사람·주소) → `CREATED`, 총액 계산. 응답: 201 + `Location` + `{"id": N}` | `USER` |
| PATCH | `/api/v1/orders/{orderId}/shipping-info` | 배송지 변경 (받는 사람·연락처·주소, `CREATED`만) → 204 | `USER` |
| POST | `/api/v1/orders/{orderId}/cancel` | 주문 취소 (`CREATED`·`PAID`만) → 204 | `USER` |
| GET | `/api/v1/orders` | 내 주문 목록 (최신순, 읽기 모델: 대표 상품명·항목 수·총액·상태) | `USER` |
| GET | `/api/v1/orders/{orderId}` | 내 주문 상세 (항목·배송지 포함, 쓰기 모델) | `USER` |
| GET | `/api/v1/admin/orders?status=` | 전체 주문 (상태 필터) | `ADMIN` |
| PATCH | `/api/v1/admin/orders/{orderId}/status` | 상태 변경 → 204 | `ADMIN` |

상태 전이: `CREATED → PAID → SHIPPING → DELIVERED`, 취소는 `CREATED`·`PAID`에서만 (`→ CANCELLED`). 그 외 전이는 409.
상품명·단가는 주문 시점의 스냅샷으로 저장합니다. (지금은 클라이언트 값을 그대로 저장)

#### 감사 로그: 백그라운드 코루틴 (12.03)

주문이 생성되면 응답을 기다리게 하지 않고 별도 코루틴으로 감사 로그를 남깁니다.

```
OrderService.createOrder ─ 커밋 ─▶ OrderAuditListener (@TransactionalEventListener AFTER_COMMIT)
    ─▶ applicationScope.launch { auditLogService.record("ORDER_CREATED", …) }  ← 즉시 반환, API 응답은 기다리지 않음
```

- `ApplicationCoroutineScope`(Bean): `SupervisorJob`(한 작업이 실패해도 다른 작업·스코프는 유지) + `Dispatchers.IO` + 예외는 에러 로그로. 앱이 종료될 때 실행 중인 작업을 최대 5초 기다린 뒤 취소합니다.
- 커밋 후에 launch 하므로 롤백된 주문은 감사 로그가 남지 않습니다. 감사 로그가 실패해도 주문에는 영향이 없습니다. (최선을 다해 남김, 잃으면 안 되는 일은 11.04 아웃박스처럼 DB에 같이 저장)
- 로그는 전용 로거 `audit`로 남깁니다. order의 웹·JPA는 블로킹 Spring MVC 그대로입니다. (상품 호출은 12.05에서 코루틴으로)

```bash
make logs s=order   # → [atcher-worker-1] audit : [Audit] Action: ORDER_CREATED, Details: Order 1 created by member 2 (total 50000)
```

#### 명령(Command) 모델 (CQRS, 09.02)

상태를 바꾸는 요청(쓰기)과 조회(읽기)를 나눕니다. 쓰기 쪽은 이렇게 흐릅니다.

```
OrderCommandController ─(HTTP 요청 + X-Member-Id → 명령)─▶ OrderService (Command Handler, @Transactional)
    ─▶ ① 애그리거트 조회 (내 주문인지 확인, 아니면 404)  ② 애그리거트 메서드 호출 ─▶ Order (규칙 검사·상태 변경)
    ─▶ 커밋 시 JPA 변경 감지로 UPDATE
```

| 명령 (`command/OrderCommands.kt`) | 애그리거트 메서드 | 규칙 (위반 시) |
|---|---|---|
| `CreateOrderCommand` | `Order.create` | 항목·배송지 필수, 상품 중복 불가 (400). 상품 판매 중·재고 확인 (409) |
| `UpdateShippingInfoCommand` | `Order.updateShippingInfo` | 결제 전(`CREATED`)에만 (409), 빈 값 불가 (400) |
| `CancelOrderCommand` | `Order.cancel` | 배송 시작 전(`CREATED`·`PAID`)에만 (409) |
| `ChangeOrderStatusCommand` | `Order.changeStatus` | 허용된 전이만 (409). `PAID`가 되면 결제 완료 이벤트 |

- 명령은 결과 데이터를 돌려주지 않습니다. 생성만 새 주문 ID를 주고, 내용은 `GET`으로 조회합니다.
- 서비스는 흐름만 조율하고 규칙은 `Order`가 지킵니다. 그래서 규칙은 스프링 없이 `OrderTest`로 검증합니다.
- 명령 객체는 HTTP 요청 DTO와 분리되어 있어 서비스가 웹 계층(`api` 패키지)에 의존하지 않습니다. (요청 → 명령 변환은 `OrderDto.kt`의 `toCommand`)

#### 조회(Query) 모델 (CQRS, 09.03)

```
OrderQueryController (GET) ─▶ OrderQueryService (readOnly)
    ├─ 내 주문 목록 ─▶ OrderSummaryRepository ─▶ order_summaries (읽기 모델: 조인·계산 없음)
    └─ 상세·관리자 ─▶ OrderRepository ─▶ orders + order_items (쓰기 모델)
```

| | 쓰기 모델 (`orders` + `order_items`) | 읽기 모델 (`order_summaries`) |
|---|---|---|
| 목적 | 규칙을 지키며 상태 변경 (애그리거트) | 목록 화면에 바로 쓸 값 |
| 구조 | 정규화 (주문 1 : 항목 N) | 비정규화 (주문당 1행: 대표 상품명, 항목 수, 총액, 상태, 주문 시각) |
| 목록 조회 비용 | 항목 조인(`@EntityGraph`) + 응답 변환 | 인덱스 `(member_id, ordered_at DESC)` 하나 |
| 코드 | `domain/Order`, `OrderRepository` | `query/OrderSummary`, `OrderSummaryRepository` (규칙 없음) |

- 두 모델은 같은 DB의 다른 테이블이지만 FK로 묶지 않았습니다. 읽기 모델은 나중에 다른 저장소(Elasticsearch, Redis 등)로 옮길 수 있습니다.
- 읽기 모델은 아래 프로젝터만 쓰고 고칩니다. `V2`·`V3` 마이그레이션 이전의 주문은 SQL로 한 번 옮겨 두었습니다.

#### 쓰기 → 읽기 동기화: 이벤트 + 프로젝터 (CQRS, 09.04)

```
OrderService (명령) ── orders + outbox 를 한 트랜잭션으로 커밋 ──▶ Debezium (11.04)
    ├─ 주문 생성       ─▶ ecommerce.orders.created        ─┐ (키 = orderId)
    └─ 상태 변경(모두) ─▶ ecommerce.orders.status-changed ─┤
                                                           ▼  그룹 order-projection-group
                                    OrderProjector (@KafkaListener) ─▶ order_summaries 생성·상태 갱신
```

- **듀얼 라이트를 하지 않습니다.** 명령 핸들러가 한 트랜잭션에서 두 모델에 모두 쓰면, 쓰기가 읽기 모델 구조를 알아야 하고 읽기 테이블까지 잠급니다. 읽기 저장소를 다른 DB로 옮기면 한 트랜잭션으로 묶을 수도 없습니다.
- 명령 핸들러는 이벤트만 던지고 읽기 모델을 모릅니다. 프로젝터는 같은 order 서비스 안에 있지만 일부러 Kafka를 거칩니다. 그래서 읽기 모델이 늦거나 실패해도 주문 처리에는 영향이 없습니다.
- **최종 일관성:** 쓰기 직후 목록에 잠깐 옛 값이 보일 수 있습니다. (로컬에서는 수십 ms) 상세 조회는 쓰기 모델을 읽어 항상 최신입니다.
- 배송지 변경은 읽기 모델에 배송지가 없어 이벤트를 내지 않습니다.

| 상황 | 프로젝터 동작 |
|---|---|
| 주문 생성 | 요약 행 생성 (대표 상품명 = 첫 항목, 항목 수, 총액, `CREATED`) |
| 같은 생성 이벤트가 다시 옴 | 이미 있으면 건너뜀 |
| 상태 변경 (결제·배송·취소) | 요약 행의 상태만 바꿈. 같은 주문의 상태 변경끼리는 같은 파티션이라 순서대로 |
| 상태 변경이 생성보다 먼저 옴 (토픽이 달라 순서 보장 없음) | 요약 행이 없으면 예외 → 0.5·1·2·4초 간격 재시도 사이에 생성이 처리되면 반영 |
| 끝내 요약 행이 없음 | `ecommerce.orders.status-changed.dlt`로 격리, 다음 메시지 계속 |

```bash
make logs s=order   # → Projecting OrderCreatedEvent: orderId=15
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group order-projection-group
```

- 이벤트는 트랜잭셔널 아웃박스로 나가므로(11.04), 커밋된 변경은 반드시 읽기 모델까지 전달됩니다. (Kafka·Debezium이 멈춰도 다시 살아나면 전달)

#### 주문 SAGA 전체 흐름 (코레오그래피, 10.05)

주문 생성부터 확정까지를 세 서비스가 이벤트로 이어 갑니다. 각 단계는 자기 DB의 로컬 트랜잭션이고, 다음 단계의 이벤트를 같은 트랜잭션으로 outbox에 남기면 Debezium이 발행합니다(11.04). (모든 키 = orderId, 파티션 3)

```
① order:   POST /api/v1/orders → CREATED ─▶ ecommerce.orders.created
② payment (payment-group):  결제(CARD, 주문 총액) ─┬─ 승인 ─▶ ecommerce.payments.completed {orderId, memberId, amount, orderLines}
                                                   └─ 거절 ─▶ ecommerce.payments.failed {orderId, memberId, reason} ─▶ order: CANCELLED (사유)
③ product (product-group):  모든 항목 재고 차감 ─┬─ 성공 ─▶ ecommerce.stock.decreased {orderId, memberId}
                                                 └─ 실패 ─▶ ecommerce.stock.decrease.failed ─▶ 보상: 결제 취소 + 주문 취소 (아래 10.04)
④ order (order-group):  CREATED → PAID ─▶ ecommerce.orders.paid ─▶ shipping: 배송 READY (07장 흐름 그대로)
```

| 결과 | 주문 | 결제 | 재고 | 배송 |
|---|---|---|---|---|
| 정상 | `PAID` | `APPROVED` | 차감 | `READY` |
| 결제 거절 (한도 초과 등) | `CANCELLED` (PG 거절 사유) | `FAILED` | 그대로 | 없음 |
| 재고 부족·판매 중지 | `CANCELLED` (재고 사유) | `CANCELLED` (환불) | 그대로 | 없음 |

- 클라이언트는 주문만 만들면 됩니다. 결제·확정은 비동기로 이어지므로, 주문 직후에는 `CREATED`이고 잠시 뒤 `PAID`(또는 `CANCELLED`)가 됩니다. (**최종 일관성**)
- 모든 단계가 **멱등**합니다: 결제는 이 주문의 결제 기록이 있으면, 재고는 `stock_deductions` 기록이 있으면, 확정은 이미 `PAID` 이후면 건너뜁니다.
- 확정 이벤트가 왔는데 주문이 이미 취소됐으면(SAGA 도중 고객이 취소) 확정하지 않고 재시도 후 `ecommerce.stock.decreased.dlt`로 보냅니다. 결제·재고가 남아 있으므로 사람이 확인해야 합니다.
- 남은 과제
  - `PAID` 주문을 고객이 취소해도 환불·재고 복구·배송 취소는 자동으로 일어나지 않습니다. (취소 SAGA는 다루지 않음)
  - 흐름 전체가 코드 여러 곳에 흩어져 있어 한눈에 보기 어렵습니다. (코레오그래피의 단점, 오케스트레이션과 비교는 10.02~10.03)

```bash
# 정상: 재고 3개짜리 상품을 2개 주문 → 잠시 뒤 PAID, 결제 APPROVED, 재고 1, 배송 READY
# 재고 부족: 같은 상품을 다시 2개 주문 → CANCELLED (재고가 부족합니다: 상품 3, 재고 1, 요청 2), 결제 CANCELLED
# 결제 거절: 1,000만 원 넘는 주문 → CANCELLED (1회 결제 한도(10000000원)를 초과했습니다.), 결제 FAILED
make logs s=payment   # → OrderCreatedEvent received ... / Payment approved for orderId: 17
make logs s=product   # → PaymentCompletedEvent received ... / Stock decreased for orderId: 17
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group product-group
```

#### SAGA 보상: 재고 차감 실패 → 주문 취소 (10.04)

여러 서비스에 걸친 주문 처리(주문 → 결제 → 재고 차감)는 한 트랜잭션으로 묶을 수 없으므로, 각 서비스가 로컬 트랜잭션을 차례로 실행하고(SAGA) 중간에 실패하면 앞 단계를 **보상 트랜잭션**으로 되돌립니다. 이 프로젝트는 중앙 지휘자 없이 이벤트로 협업하는 **코레오그래피** 방식입니다.

```
product: 재고 차감 실패 ─▶ ecommerce.stock.decrease.failed  {orderId, memberId, reason, orderLines}
    ├─ payment (payment-compensation-group): 승인된 결제 취소(환불)
    └─ order   (order-compensation-group):   주문 CANCELLED + 취소 사유 ─▶ 상태 변경 이벤트 ─▶ 목록(읽기 모델)도 취소
```

- 두 서비스는 같은 이벤트를 **다른 컨슈머 그룹**으로 각자 받습니다. 서로를 모르고, 누구도 "취소하라"고 명령하지 않습니다.
- 보상은 반드시 **멱등**해야 합니다. (같은 실패 이벤트가 여러 번 올 수 있음) 이미 취소된 주문·환불된 결제는 건너뜁니다.
- 보상이 실패하면(PG 장애, 배송이 시작돼 취소 불가 등) 예외를 던져 재시도하고, 끝내 실패하면 `ecommerce.stock.decrease.failed.dlt`에 남겨 사람이 처리합니다. 로그만 남기고 삼키면 돈은 나갔는데 주문만 취소되는 불일치가 조용히 남습니다.
- 실패 이벤트는 10.05부터 product가 발행합니다. 아래처럼 직접 넣어 보상만 따로 확인할 수도 있습니다.

```bash
# 재고 차감 실패를 흉내 내기 (주문 16, 결제 승인 상태에서)
echo '16:{"orderId":16,"memberId":7,"reason":"재고가 부족합니다: 마우스","orderLines":[{"productId":2,"quantity":2}]}' | \
  docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 \
  --topic ecommerce.stock.decrease.failed --reader-property parse.key=true --reader-property key.separator=:
# → order 16: CANCELLED (cancelReason: 재고가 부족합니다: 마우스), payment: CANCELLED
```

#### 결제 완료 이벤트 발행 (07.04 → 08.04 → 11.04 아웃박스)

주문이 `PAID`로 바뀌면 `OrderPaidEvent`를 Kafka 토픽 `ecommerce.orders.paid`로 발행합니다. (구독: shipping)

```
OrderService.changeStatus(PAID) ─▶ ApplicationEventPublisher (스프링 내부 이벤트)
    ─(같은 트랜잭션)─▶ OrderEventRecorder ─▶ outbox (topic = ecommerce.orders.paid, aggregate_id = orderId)
    ─(커밋 → WAL)─▶ Debezium ─ key = orderId ─▶ ecommerce.orders.paid 파티션 0~2
```

```json
{"orderId":8,"memberId":2,"totalAmount":40000,"orderLines":[{"productId":2,"quantity":2}],
 "receiverName":"구매자","receiverPhone":"010-0000-0000","address":"서울"}
```

- **파티셔닝 키 = orderId**: 같은 주문의 이벤트는 항상 같은 파티션으로 가서 순서가 보장됩니다. (다른 주문끼리는 파티션별로 병렬 처리)
- 토픽은 발행자인 order가 `NewTopic` Bean으로 만듭니다. (파티션 3, 복제 1. `KafkaTopicConfig`)
- 값은 JSON, 타입 헤더(`__TypeId__`)는 붙이지 않습니다. 구독자는 자기 클래스로 받습니다.
- 롤백된 변경(예: 취소된 주문을 PAID로 바꾸려다 409)은 outbox에도 남지 않아 발행되지 않습니다. 커밋된 변경은 반드시 발행됩니다. (아래 트랜잭셔널 아웃박스 절)

```bash
make db s=order     # → select event_type, topic, aggregate_id from outbox order by created_at desc;
# 발행된 이벤트 직접 보기 (키 포함)
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic ecommerce.orders.paid --from-beginning --formatter-property print.key=true --formatter-property print.partition=true
```

#### product 호출 (06.01 OpenFeign → 12.05 WebClient + 코루틴)

주문 생성 시 항목마다 product-service의 `GET /api/v1/products/{id}`를 호출해 확인합니다.

| 상황 | 응답 |
|---|---|
| 없는 상품 (product가 404) | 400 `존재하지 않는 상품입니다` |
| 판매 중지(`STOPPED`) 상품 | 409 `판매 중인 상품이 아닙니다` |
| 재고 < 주문 수량 | 409 `재고가 부족합니다: 키보드 (재고 3, 주문 5)` |

```kotlin
// 06.01~11.04: 선언적 Feign 클라이언트 (호출 스레드가 응답까지 블로킹)
@FeignClient(name = "product-service")
interface ProductServiceClient { @GetMapping("/api/v1/products/{productId}") fun getProduct(@PathVariable productId: Long): ProductResponse }

// 12.05: @LoadBalanced WebClient + 코루틴 (응답을 기다리는 동안 코루틴만 일시 중단, 스레드는 반납)
@Component
class ProductServiceClient(webClientBuilder: WebClient.Builder /* @LoadBalanced */, …) {
    private val webClient = webClientBuilder.clone().baseUrl("http://product-service").build()

    suspend fun getProduct(productId: Long): ProductResponse =
        circuitBreaker.executeSuspendFunction { timeLimiter.executeSuspendFunction { retry.executeSuspendFunction {
            webClient.get().uri("/api/v1/products/{productId}", productId).retrieve().awaitBody<ProductResponse>()
        } } }   // + 폴백 (아래 06.05)
}

// OrderService.createOrder (suspend): 상품마다 동시에 조회 → 확인 → 저장만 짧은 JPA 트랜잭션 (Dispatchers.IO)
val products = supervisorScope { command.lines.map { async { productServiceClient.getProduct(it.productId) } }.map { it.await() } }
```

- 서비스 이름(`http://product-service`)으로 부르면 `@LoadBalanced`가 Consul에서 인스턴스를 찾아 실제 주소로 바꿉니다. (`client/WebClientConfig`) 타임아웃은 Netty `HttpClient`에 연결 1초·응답 2초(`clients.connect-timeout`/`response-timeout`)로 겁니다.
- 주문 생성 컨트롤러도 `suspend`라 Spring MVC가 비동기로 처리합니다. 상품 응답을 기다리는 동안 Tomcat 스레드는 반납되고, 이어지는 처리는 Netty 스레드(`reactor-http-nio`)에서 재개됩니다. JPA 저장은 다시 `Dispatchers.IO`로 옮깁니다.
- 상품이 여러 개면 동시에 조회해, 1.5초 걸리는 상품 2개 주문이 3초가 아니라 약 1.5초에 끝납니다. (`ProductResilienceTest`)
- 서비스끼리는 게이트웨이를 거치지 않고 직접 호출합니다. (JWT 검사 없음, 내부 통신)
- 여기서는 재고 **확인**만 합니다. 실제 차감은 결제 뒤 SAGA의 product 단계에서 합니다. (10.05)
- 06.01 시점의 문제: product가 죽으면 order가 Feign 기본 타임아웃(연결 10초, 읽기 60초)만큼 기다리고, 그동안 게이트웨이가 먼저 504(5초)를 반환했습니다. → 06.04의 타임아웃·서킷 브레이커로 해결

#### 서킷 브레이커 (Resilience4j, 06.04)

product 장애가 order로 번지지 않도록 product 호출을 서킷 브레이커로 감쌉니다. (12.05부터 `resilience4j-kotlin`의 suspend 함수용 `executeSuspendFunction`) 설정은 `config-repo/order-service.yml`의 `resilience4j.*`입니다.

```
CLOSED ──(최근 10번 중 50% 이상 실패)──▶ OPEN ──(5초 후)──▶ HALF_OPEN ──(시험 호출 3번 성공)──▶ CLOSED
                                         │ product를 호출하지 않고 즉시 실패      └──(하나라도 실패)──▶ OPEN
```

| 설정 | 값 | 의미 |
|---|---|---|
| `sliding-window-size` / `minimum-number-of-calls` | 10 / 10 | 최근 10번 호출로 실패율 계산 |
| `failure-rate-threshold` | 50 | 50% 이상 실패하면 OPEN |
| `wait-duration-in-open-state` | 5s | OPEN 유지 시간 |
| `permitted-number-of-calls-in-half-open-state` | 3 | 복구 확인용 시험 호출 수 |
| `ignore-exceptions` | 4xx | 없는 상품(404) 등은 장애로 세지 않음 |
| HTTP 타임아웃 / TimeLimiter | 연결 1초·응답 2초 / 4초 (재시도 포함 전체) | 게이트웨이(5초)보다 먼저 실패 |

| 상황 | order 응답 | 걸린 시간 (실측, 06.05 기준) |
|---|---|---|
| 정상 | 201 | 0.3초 |
| product 중지, 서킷 CLOSED | 재시도 3번 후 폴백 → 503 `일시적인 오류로 주문할 수 없습니다...` | 약 3.2초 (06.04 재시도 없을 때 약 1초) |
| 서킷 OPEN (10번째 호출부터) | 폴백 → 503 (같은 안내) | 약 0.01초 (호출 안 함) |
| product 복구 후 5초 경과 | 201 × 3 → CLOSED | |

```bash
docker compose stop product
# 주문을 10번 이상 보낸 뒤 서킷 상태 확인 (dev 프로파일에서만 노출)
curl -s localhost:8083/actuator/circuitbreakers | jq '.circuitBreakers["product-service"]'
curl -s localhost:8083/actuator/circuitbreakerevents/product-service | jq '.circuitBreakerEvents[] | select(.type=="STATE_TRANSITION")'
docker compose start product
```

- 서킷·재시도·타임 리미터 이름은 모두 `product-service`입니다. (`ProductServiceClient.SERVICE`, 06장에서는 Feign 클라이언트 이름) 서비스 하나에 서킷 하나라, product의 어느 API가 실패하든 함께 집계됩니다.
- 폴백(06.05)이 있으므로 서킷 OPEN·타임아웃·5xx 모두 예외 대신 폴백 응답이 됩니다. 아래 표의 실측값은 06.05(재시도 포함) 기준입니다.

#### 재시도 · 폴백 (06.05)

```
OrderService ─▶ [서킷 브레이커 + TimeLimiter 4초 ─▶ (Retry 최대 3번 ─▶ HTTP 호출)] ─▶ product
                       │ 실패(재시도까지 모두 실패, 서킷 OPEN 포함)
                       ▼
               폴백 (12.05: ProductServiceClient 의 catch, 06.05: Feign FallbackFactory) ─▶ "상품 정보 조회 불가" 응답 ─▶ 503 부드러운 안내
```

| 패턴 | 대응하는 장애 | 이 프로젝트 |
|---|---|---|
| 재시도 | 일시적 오류 (순간 네트워크 오류, 배포 중 503) | `resilience4j.retry.instances.product-service`: 최대 3번, 100ms 간격, GET 조회만, 연결 실패·응답 타임아웃(`WebClientRequestException`)·502/503/504만 |
| 서킷 브레이커 | 지속적 장애 | 재시도까지 모두 실패해야 실패 1건. 일시적 오류는 서킷에 영향 없음 |
| 폴백 | 실패했을 때의 대체 동작 | 404 → 400 (없는 상품), 그 외 → "조회 불가" 기본 응답 → 503 "일시적인 오류로 주문할 수 없습니다. 잠시 후 다시 시도해주세요." |

- 대가: product가 완전히 죽으면 서킷이 열리기 전까지는 주문 하나가 재시도 때문에 약 3.2초(연결 타임아웃 1초 × 3 + 대기) 걸립니다. (06.04는 약 1초, 12.05에서 상품 2개 주문도 동시 조회라 약 3.3초) 서킷이 열린 뒤에는 즉시 폴백합니다.
- 응답이 계속 2초를 넘기면 2번째 시도 중 타임 리미터(4초)가 끊고 폴백합니다. (게이트웨이 5초 안에 503)
- 폴백에서 캐시(13장 Redis)의 오래된 상품 정보를 돌려주는 방식으로 발전시킬 수 있습니다.

### payment (결제)

| Method | Path | 설명 | 인증 |
|---|---|---|---|
| POST | `/api/v1/payments` | 결제 요청 (주문 ID·금액·수단 `CARD`/`BANK_TRANSFER`/`EASY_PAY`) → 승인 201, PG 거절 402 | `USER` |
| GET | `/api/v1/payments?orderId=` | 내 결제 목록 | `USER` |
| GET | `/api/v1/payments/{paymentId}` | 내 결제 상세 | `USER` |
| POST | `/api/v1/payments/{paymentId}/cancel` | 결제 취소(환불), `APPROVED`만 | `USER` |
| GET | `/api/v1/admin/payments?status=` | 전체 결제 (상태 필터) | `ADMIN` |

- 외부 PG는 `PaymentGateway` 인터페이스로 추상화하고, 학습용 `MockPaymentGateway`가 즉시 승인합니다. 1회 한도(1,000만 원)를 넘으면 거절되어 `FAILED` 이력이 남습니다.
- 같은 주문에 승인된 결제는 하나만 허용합니다. (서비스 검사 409 + DB 부분 유니크 인덱스 `WHERE status = 'APPROVED'`로 동시 요청도 차단) 실패·취소 후에는 다시 결제할 수 있습니다.
- **주문 SAGA 결제 (10.05):** `ecommerce.orders.created`를 구독(`payment-group`)해 주문 총액을 `CARD`로 결제합니다. 승인 → `ecommerce.payments.completed`(차감할 상품·수량 포함), 거절 → `FAILED` 기록 + `ecommerce.payments.failed`. 이 주문의 결제 기록이 이미 있으면 건너뜁니다. (`saga/PaymentSagaConsumer`, `PaymentService.payForOrder`)
- 위 결제 API는 운영자 개입·테스트용으로 남겨 두었습니다. SAGA가 이미 결제한 주문에 다시 요청하면 409입니다.
- **SAGA 보상 (10.04):** `ecommerce.stock.decrease.failed`를 구독(`payment-compensation-group`)해, 그 주문의 승인된 결제를 PG 취소 후 `CANCELLED`로 바꿉니다. 이미 환불됐으면 건너뛰고, 결제가 없으면 재시도 후 DLT. (`saga/PaymentCompensationConsumer`, 위 order 절의 흐름도 참고)

### shipping (배송)

| Method | Path | 설명 | 인증 |
|---|---|---|---|
| GET | `/api/v1/shipments?orderId=` | 내 배송 목록 (주문별 배송 추적) | `USER` |
| GET | `/api/v1/shipments/{shipmentId}` | 내 배송 상세 | `USER` |
| POST | `/api/v1/admin/shipments` | 배송 수동 생성 (이벤트를 놓쳤을 때. 주문당 하나, 중복 409) → `READY` (201) | `ADMIN` |
| GET | `/api/v1/admin/shipments?status=` | 전체 배송 (상태 필터) | `ADMIN` |
| POST | `/api/v1/admin/shipments/{shipmentId}/ship` | 발송 (택배사·운송장 번호) `READY → SHIPPED` | `ADMIN` |
| POST | `/api/v1/admin/shipments/{shipmentId}/deliver` | 배송 완료 `SHIPPED → DELIVERED` | `ADMIN` |
| POST | `/api/v1/admin/shipments/{shipmentId}/cancel` | 배송 취소 (`READY`만) | `ADMIN` |

- 배송은 주문이 `PAID`가 될 때 발행되는 결제 완료 이벤트를 받아 자동으로 만들어집니다. (07.05)

#### 이벤트 구독 (@KafkaListener, 07.03 · 07.05 → 08.04)

| 구성 | 이 프로젝트 |
|---|---|
| 리스너 | `ShippingEventConsumer.handleOrderPaidEvent(@Payload event, 키, 파티션, 오프셋)` → `ShipmentService.startShipping` (배송 `READY` 생성) |
| 토픽 / 그룹 | `ecommerce.orders.paid` / `shipping-service-group` (`@KafkaListener`에 직접) |
| 동시성 | 리스너 스레드 3개 = 파티션 3개 (`config-repo/shipping-service.yml`의 `spring.kafka.listener.concurrency`) |
| 역직렬화·재시도·DLT | `KafkaConsumerConfig`의 컨테이너 팩토리 (`ErrorHandlingDeserializer` + `JacksonJsonDeserializer`, `DefaultErrorHandler`) |

- 같은 그룹의 인스턴스(스레드)들은 파티션을 나눠 가집니다. 파티션 하나는 그룹 안에서 한 컨슈머만 읽으므로 배송이 중복 생성되지 않고, 같은 주문의 이벤트는 순서대로 처리됩니다. 스레드·인스턴스를 파티션 수보다 늘리면 남는 쪽은 놉니다.
- 그룹 이름을 Stream 때와 같게 두어, 교체 후에도 커밋된 오프셋을 이어받습니다. (놓치거나 다시 처리하는 메시지 없음)

| 상황 | 동작 |
|---|---|
| 정상 | 이벤트의 주문 ID·회원 ID·받는 사람 정보로 배송 `READY` 생성 |
| 같은 이벤트가 다시 옴 (Kafka는 "최소 한 번" 전달) | 멱등성: 이미 배송이 있으면 건너뜀 (`already started` 로그). 동시에 와도 `order_id` 유니크 제약이 막음 |
| 처리 중 예외 (DB 장애 등) | 리스너가 예외를 잡지 않음 → 에러 핸들러가 총 3번 시도 (1초 → 2초 백오프) |
| 재시도해도 실패 (Poison Pill, 예: 받는 사람 이름이 빈 이벤트) | DLT 토픽 `ecommerce.orders.paid.dlt`로 격리 (실패 원인은 `kafka_dlt-exception-*` 헤더), 다음 메시지는 계속 처리 |
| JSON으로 읽을 수 없는 메시지 | 재시도 없이 원본 바이트 그대로 DLT로 |

```bash
# 주문을 PAID 로 바꾸면 배송이 자동 생성된다 (아래 호출 예시 참고)
make logs s=shipping   # → Received OrderPaidEvent (key=10, partition=1, offset=0) ... / Shipment created for orderId: 10
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group shipping-service-group
# DLT 에 격리된 메시지 확인 (원본 키·실패 원인 헤더 포함)
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic ecommerce.orders.paid.dlt --from-beginning --formatter-property print.key=true --formatter-property print.headers=true
```

- 리스너에서 예외를 삼키면 메시지가 '처리됨'으로 커밋되어 유실되므로, 잡지 않고 에러 핸들러에 맡깁니다.
- DLT에 쌓인 메시지는 원인을 고친 뒤 수동으로 다시 발행해 복구합니다.
- 실행 중에 토픽 파티션을 늘리면 컨슈머는 메타데이터 갱신(최대 5분, `metadata.max.age.ms`) 뒤에 새 파티션을 받습니다. 그 사이 새 파티션에 쌓인 메시지는 `earliest` 덕분에 처음부터 읽혀 유실되지 않습니다.
- 07장에서 실행하던 스택에는 Stream의 DLQ 토픽 `error.ecommerce.orders.paid.shipping-service-group`이 남아 있습니다. (`make clean` 후 다시 띄우면 사라짐)

#### Spring Cloud Stream(07장) vs Spring Kafka(08.04)

| | Spring Cloud Stream (07장) | Spring Kafka (08.04, 현재) |
|---|---|---|
| 코드 | 표준 함수(`Consumer`)·`StreamBridge`. Kafka API 없음 | `KafkaTemplate`·`@KafkaListener`. Kafka에 직접 의존 |
| 연결 | 바인딩 이름(`onOrderPaid-in-0`) ↔ 토픽을 yml로 | 토픽·그룹을 코드에 |
| 브로커 교체 | 바인더 의존성·설정만 바꾸면 됨 (RabbitMQ 등) | 코드 수정 필요 |
| Kafka 기능 | 키·헤더는 Stream 방식(메시지 헤더·표현식)으로 간접 지정 | 키·파티션·오프셋·헤더, 커밋 제어, 에러 핸들러를 직접 |
| 재시도·DLQ | yml 몇 줄 (`max-attempts`, `enable-dlq`) | 에러 핸들러 Bean (`DefaultErrorHandler` + 복구기) |
| 이 프로젝트에서 | Spring Cloud Bus가 계속 사용 (설정 리프레시) | 비즈니스 이벤트 (order → shipping) |

07장 Stream 버전 코드는 커밋 `8f5503f`에서 볼 수 있습니다.

### 호출 예시 (게이트웨이 8080)

```bash
G=http://localhost:8080; J='Content-Type: application/json'
ADMIN=$(curl -s -X POST $G/api/v1/members/login -H "$J" -d '{"email":"admin@example.com","password":"admin1234"}' | jq -r .accessToken)
curl -X POST $G/api/v1/admin/products -H "$J" -H "Authorization: Bearer $ADMIN" \
  -d '{"name":"기계식 키보드","description":"청축","price":89000,"stockQuantity":10}'
curl -G $G/api/v1/products --data-urlencode 'keyword=키보드'          # 토큰 없이 조회

# (TOKEN: 일반 회원 토큰, 위 인증·인가 흐름 참고)
curl -X POST $G/api/v1/orders -H "$J" -H "Authorization: Bearer $TOKEN" \
  -d '{"items":[{"productId":1,"productName":"기계식 키보드","unitPrice":89000,"quantity":2}],"receiverName":"홍길동","receiverPhone":"010-1234-5678","address":"서울"}'
# → 201, Location: /api/v1/orders/1, {"id":1}
# 배송지 변경은 결제 전(CREATED)에만 가능 → SAGA 가 빨리 끝나면 409. (PATCH /api/v1/orders/{id}/shipping-info)
# → SAGA: 결제(자동) → 재고 차감 → 주문 PAID → 배송 READY 가 이어서 일어남 (10.05)
curl $G/api/v1/orders/1 -H "Authorization: Bearer $TOKEN"              # 잠시 뒤 status: PAID
curl "$G/api/v1/payments?orderId=1" -H "Authorization: Bearer $TOKEN"  # APPROVED
curl -X POST $G/api/v1/admin/shipments/1/ship -H "$J" -H "Authorization: Bearer $ADMIN" -d '{"carrier":"CJ대한통운","trackingNumber":"123456789"}'
curl "$G/api/v1/shipments?orderId=1" -H "Authorization: Bearer $TOKEN"   # 배송 추적
```

> 한글 쿼리 파라미터는 URL 인코딩해서 보내야 합니다. (인코딩하지 않으면 게이트웨이(Netty)가 400으로 거절)

### 로컬 실행 / 테스트

```bash
docker compose up -d consul kafka config-service order-db   # 예: order
cd order && ./gradlew bootRun     # DB 기본 주소: localhost:5435/order (config-repo/order-service.yml)
./gradlew test                    # Testcontainers PostgreSQL, Docker 필요
```

- order·payment·product 테스트는 Postgres(`wal_level=logical`)·Kafka·Debezium Connect 컨테이너를 한 네트워크에 띄우고, `debezium/connectors/*.json`을 DB 접속 정보만 바꿔 등록합니다. (product는 `product-outbox`와 캐시 무효화용 `product-cache` 둘) (`TestcontainersConfiguration`, `DebeziumOutboxConnector`) 이벤트가 운영과 같은 경로로 나갑니다.

| 서비스 | DB (호스트 포트) | 마이그레이션 | 테스트 |
|---|---|---|---|
| product | `product` (5434) | V1 `products` / V2 `stock_deductions` (재고 차감 멱등성) / V3 `outbox` | `ProductTest`(도메인: 재고·상태), `ProductControllerTest`(관리자 CRUD, 검색·페이징, 400/404), `StockSagaTest`(Testcontainers Kafka: 결제 완료 이벤트 → 여러 상품 재고 차감·성공 이벤트, 하나라도 부족하면 아무것도 차감 안 하고 실패 이벤트(사유), 판매 중지·없는 상품도 실패 이벤트, 중복 이벤트는 한 번만 차감), `ProductCacheTest`(Testcontainers Redis: 프록시 여부, 첫 조회 시 `products::{id}`에 JSON 저장, 두 번째는 DB를 읽지 않음, 캐시별 TTL 10분, 등록 안 한 캐시 이름은 없음, SQL로 DB를 직접 고쳐도 CDC 이벤트로 캐시 삭제, 없는 상품은 캐시 안 함, 수정·재고 변경 후 무효화, 트랜잭션 안에서는 지우지 않고 커밋 뒤에, 롤백되면 그대로, SAGA 재고 차감도 무효화), `ErrorLoggingCacheWriterTest`(단위: Redis 쓰기 실패는 예외 대신 로그) |
| order | `order` (5435) | V1 `orders`, `order_items` / V2 `order_summaries` (읽기 모델, 기존 주문 이관) / V3 읽기 모델 재동기화 / V4 `cancel_reason` / V5 `outbox` | `OrderTest`(생성 검증·상태 전이·배송지 변경 규칙), `OrderControllerTest`(생성 응답은 ID·`Location`만, 내 주문 목록은 읽기 모델에서 최신순·요약 필드만, 취소 204·다른 회원 404, 배송지 변경 204·결제 후 409·빈 값 400, 관리자 전이, 401/404/409, 없는 상품 400·재고 부족 409·판매 중지 409). `OrderEventPublishTest`(PAID 시 Testcontainers Kafka 토픽에 이벤트 도착·내용·키(orderId) 확인, `__TypeId__` 헤더 없음, 토픽 파티션 3개, 결제 전 바꾼 배송지가 이벤트에 실림, 취소·실패한 변경은 미발행), `OrderCompensationTest`(재고 차감 실패 이벤트 → 주문 취소·사유·목록 반영, PAID 주문도 취소, 중복 이벤트는 첫 사유 유지), `OutboxTest`(주문과 이벤트가 한 트랜잭션으로 outbox에 저장, Debezium이 그 토픽으로 발행(키·값·헤더), 한 트랜잭션의 이벤트는 저장 순서대로, 롤백된 변경은 outbox에도 없음, 트랜잭션 밖 저장은 예외, 7일 지난 행만 정리), `OrderSagaTest`(재고 차감 성공 → PAID·배송용 결제 완료 이벤트·목록 반영, 중복 이벤트는 한 번만 확정, 취소된 주문은 DLT, 결제 거절 → 사유와 함께 취소), `OrderProjectorTest`(주문 생성 → 잠시 뒤 목록에 요약, 결제 → 취소가 차례로 반영, 상태 변경이 생성보다 먼저 와도 재시도로 반영, 중복 생성은 하나만, 끝내 없는 주문은 DLT), `OrderAuditTest`(단위: 감사 로그를 기다리지 않고 바로 반환·백그라운드에서 기록, 한 작업이 실패해도 스코프 유지, 종료 시 실행 중 작업을 기다림·제한 시간 넘으면 취소), `ProductResilienceTest`(503 두 번 후 성공 시 재시도로 201·총 3번 호출, 3번 모두 503이면 폴백·서킷 실패 1건, 500·404는 재시도 안 함, 500 연속 시 OPEN·이후 호출 차단, HALF_OPEN → CLOSED 복구, 404는 폴백 없이 400·실패로 세지 않음, 상품 2개를 동시에 조회, 응답 타임아웃 재시도 후 타임 리미터 4초에서 폴백). product는 MockWebServer(`FakeProductService`)를 `SimpleDiscoveryClient`에 `product-service`로 등록해 실제 WebClient HTTP 호출(`@LoadBalanced`)로 검증. 주문 생성 POST는 suspend 핸들러라 `awaitAsync()`(MockMvc `asyncDispatch`)로 결과를 기다림 |
| payment | `payment` (5436) | V1 `payments` (승인 결제 부분 유니크 인덱스) / V2 `outbox` | `PaymentTest`(승인·실패·취소), `PaymentControllerTest`(승인·중복 409·한도 초과 402·취소 후 재결제), `PaymentCompensationTest`(Testcontainers Kafka: 재고 차감 실패 이벤트 → 승인 결제 취소, 중복 이벤트는 한 번만, 결제 없는 주문은 DLT), `PaymentSagaTest`(주문 생성 이벤트 → 승인·결제 완료 이벤트(상품·수량 포함), 한도 초과 → `FAILED`·결제 실패 이벤트, 중복 이벤트는 한 번만 결제) |
| shipping | `shipping` (5437) | V1 `shipments` (주문 ID 유니크) | `ShipmentTest`(상태 전이), `ShipmentControllerTest`(생성·중복 409·발송·완료·고객 추적), `ShippingEventConsumerTest`(Testcontainers Kafka에 일반 `KafkaProducer`로 키 + JSON 발행 → 배송 `READY` 생성, 중복 이벤트는 하나만, 처리 실패는 3번 시도 후 DLT(실패 원인 헤더)·다음 메시지 정상 처리, 깨진 JSON은 원본 그대로 DLT) |
