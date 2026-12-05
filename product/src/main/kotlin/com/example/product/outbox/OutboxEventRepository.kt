package com.example.product.outbox

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.LocalDateTime
import java.util.UUID

interface OutboxEventRepository : JpaRepository<OutboxEvent, UUID> {

    /** 보관 기간이 지난 이벤트 삭제 (이미 WAL 로 읽혀 발행된 행) */
    @Modifying
    @Query("delete from OutboxEvent e where e.createdAt < :before")
    fun deleteCreatedBefore(before: LocalDateTime): Int
}
