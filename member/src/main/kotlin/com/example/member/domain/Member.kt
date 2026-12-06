package com.example.member.domain

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table

/**
 * 회원 (12.04: JPA @Entity → Spring Data R2DBC 매핑)
 * jakarta.persistence 어노테이션 대신 Spring Data 공통 @Table·@Id 를 쓴다. 프로퍼티 이름은 snake_case 컬럼에 매핑된다.
 * R2DBC 는 연관관계·컬렉션 테이블을 매핑하지 않으므로, 역할은 members.roles 배열 컬럼에 둔다 (V4 마이그레이션).
 */
@Table("members") // 'member'는 DB 예약어일 수 있으므로 'members' 사용
class Member(
    val email: String,
    val name: String,
    val address: String,
    val password: String, // BCrypt 해시 (평문 저장 금지)

    // 역할 목록 (기본 USER). 로그인 시 JWT 'roles' 클레임에 담긴다. PostgreSQL varchar[] ↔ Set<Role>
    val roles: Set<Role> = setOf(Role.USER),
) : BaseEntity() {

    @Id
    var id: Long? = null // DB가 생성 (null 이면 새 회원 → INSERT, 저장 후 채워짐)
        private set
}
