package com.example.product.outbox

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.LocalDateTime

/**
 * 발신함 정리: 보관 기간(기본 7일)이 지난 이벤트를 지운다. (wikidocs 11.04 의 "(선택) 삭제 프로세스")
 *
 * Debezium 은 테이블이 아니라 WAL(커밋 로그)을 읽으므로, 행을 지워도 아직 못 읽은 INSERT 는 그대로 발행된다.
 * (복제 슬롯이 읽지 않은 WAL 을 남겨 둔다) 행을 남겨 두는 이유는 무엇이 언제 나갔는지 확인하기 위해서다.
 */
@Configuration
@EnableScheduling
class OutboxCleaner(
    private val outboxEventRepository: OutboxEventRepository,
    @Value("\${outbox.retention:7d}") private val retention: Duration,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "\${outbox.cleanup-interval:1h}", initialDelayString = "1m")
    @Transactional
    fun deleteOldEvents() {
        val deleted = outboxEventRepository.deleteCreatedBefore(LocalDateTime.now().minus(retention))
        if (deleted > 0) log.info("Deleted {} outbox events older than {}", deleted, retention)
    }
}
