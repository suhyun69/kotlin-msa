package com.example.member.domain

import kotlinx.coroutines.flow.Flow
import org.springframework.data.repository.kotlin.CoroutineCrudRepository

/**
 * 회원 리포지토리 (12.04: JpaRepository → CoroutineCrudRepository)
 * save·findById·deleteAll 등 기본 CRUD 가 suspend 함수로 제공되고, 여러 건은 Flow 로 받는다.
 * 쿼리는 메서드 이름으로 만든다 (JPA 와 같은 규칙).
 */
interface MemberRepository : CoroutineCrudRepository<Member, Long> {

    /** 이메일을 기준으로 회원을 조회한다. */
    suspend fun findByEmail(email: String): Member?

    /** 전체 회원 (ID 순) */
    fun findAllByOrderById(): Flow<Member>
}
