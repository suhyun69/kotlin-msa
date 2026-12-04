package com.example.shipping.domain

import jakarta.persistence.Column
import jakarta.persistence.EntityListeners
import jakarta.persistence.MappedSuperclass
import org.springframework.data.annotation.CreatedDate
import org.springframework.data.annotation.LastModifiedDate
import org.springframework.data.jpa.domain.support.AuditingEntityListener
import java.time.LocalDateTime

@MappedSuperclass // 공통 매핑 정보를 포함하는 클래스
@EntityListeners(AuditingEntityListener::class) // 엔티티 이벤트를 감지하여 자동 적용
abstract class BaseEntity {

    @CreatedDate // 엔티티 생성 시 자동으로 날짜 주입
    @Column(updatable = false)
    var createdAt: LocalDateTime? = null
        protected set // 외부에서 수정 불가 (all-open 플러그인으로 open 프로퍼티가 되므로 private 불가)

    @LastModifiedDate // 엔티티 수정 시 자동으로 날짜 주입
    var updatedAt: LocalDateTime? = null
        protected set
}
