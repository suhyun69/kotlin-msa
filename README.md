# kotlin-msa

코틀린 + 스프링 부트로 이커머스 MSA를 단계적으로 구축하는 학습용 프로젝트입니다.
위키독스 『[속성 스프링 클라우드와 서비스 메시](https://wikidocs.net/298420)』의 흐름을 따라가며,
책의 예제를 최신 버전(Spring Boot 4 / Kotlin 2.4 / Java 25)에 맞춰 구현합니다.

## 서비스 구성

| 서비스 | 경로 | 설명 | 상태 |
|---|---|---|---|
| member | [`member/`](member) | 회원 API | 03장 01절 (API 골격) |

## 기술 스택

- Kotlin 2.4.21
- Spring Boot 4.2.0 (Spring MVC, Spring Data JPA, Actuator)
- Java 25
- Gradle 9.9 (Kotlin DSL)

## member 서비스

### 패키지 구조

```
member/src/main/kotlin/com/example/member
├── MemberApplication.kt
├── api/          # Controller, DTO
└── service/      # 비즈니스 로직
```

### 실행

```bash
cd member
./gradlew bootRun
```

애플리케이션은 `http://localhost:8080`에서 실행됩니다.
현재는 DB 연동 전 단계라 H2 인메모리 DB로 기동하며, 서비스는 임시 데이터를 반환합니다.

### 테스트

```bash
cd member
./gradlew test
```

### API

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/v1/members/join` | 회원 가입 |
| GET | `/api/v1/members/{memberId}` | 회원 조회 |
| GET | `/actuator/health` | 헬스 체크 |

```bash
curl -X POST http://localhost:8080/api/v1/members/join \
  -H 'Content-Type: application/json' \
  -d '{"email":"hong@example.com","name":"홍길동","address":"서울"}'

curl http://localhost:8080/api/v1/members/1
```
