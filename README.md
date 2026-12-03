# kotlin-msa

코틀린 + 스프링 부트로 이커머스 MSA를 단계적으로 구축하는 학습용 프로젝트입니다.
위키독스 『[속성 스프링 클라우드와 서비스 메시](https://wikidocs.net/298420)』의 흐름을 따라가며,
책의 예제를 최신 버전(Spring Boot 4 / Kotlin 2.4 / Java 25)에 맞춰 구현합니다.

## 서비스 구성

| 서비스 | 경로 | 설명 | 상태 |
|---|---|---|---|
| member | [`member/`](member) | 회원 API | 03장 03절 (Kotest 단위/통합 테스트) |

## 기술 스택

- Kotlin 2.4.21, Java 25
- Spring Boot 4.2.0 (Spring MVC, Spring Data JPA, Actuator)
- PostgreSQL 17, Flyway
- Gradle 9.9 (Kotlin DSL)
- Docker Compose
- 테스트: Kotest 6, MockK, Testcontainers

## 프로젝트 구조

```
kotlin-msa/
├── docker-compose.yml   # member-db(PostgreSQL) + member
├── Makefile             # make up / down / clean ...
└── member/              # 회원 서비스 (독립 Gradle 프로젝트)
    ├── Dockerfile       # multi-stage 빌드 (JDK 25 → JRE 25)
    └── src/
```

## 빠른 시작

Docker와 `make`가 필요합니다.

```bash
make up
```

한 번에 다음을 수행합니다.

1. PostgreSQL 컨테이너 구동 (헬스 체크 통과까지 대기)
2. member 이미지 빌드 및 기동 → 기동 시 Flyway가 스키마 초기화
3. `/actuator/health`가 `UP`이 될 때까지 대기

| 명령 | 설명 |
|---|---|
| `make up` | DB + 스키마 초기화 + member API 기동 |
| `make down` | 중지 (DB 데이터 유지) |
| `make clean` | 중지 + DB 볼륨 삭제 |
| `make logs` | member 로그 보기 |
| `make ps` | 컨테이너 상태 |
| `make db` | psql 접속 |

호스트 포트 기본값은 member API `8081`, DB `5433`이며, `MEMBER_PORT`, `MEMBER_DB_PORT` 환경변수로 바꿀 수 있습니다.

```bash
MEMBER_PORT=9000 make up
```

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

```bash
curl -X POST http://localhost:8081/api/v1/members/join \
  -H 'Content-Type: application/json' \
  -d '{"email":"hong@example.com","name":"홍길동","address":"서울"}'

curl http://localhost:8081/api/v1/members/1
```
