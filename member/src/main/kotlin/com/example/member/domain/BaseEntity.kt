package com.example.member.domain

import org.springframework.data.annotation.CreatedDate
import org.springframework.data.annotation.LastModifiedDate
import java.time.LocalDateTime

/**
 * 생성·수정 시각 (Spring Data 공통 Auditing: @EnableR2dbcAuditing 이 저장 시 채운다)
 * JPA 의 @MappedSuperclass·@EntityListeners 없이 Spring Data 공통 어노테이션만 쓴다. (12.04)
 */
abstract class BaseEntity {

    @CreatedDate
    var createdAt: LocalDateTime? = null
        protected set

    @LastModifiedDate
    var updatedAt: LocalDateTime? = null
        protected set
}
