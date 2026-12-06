package com.example.order.audit

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 감사 로그 (12.03 예시). 누가 언제 무엇을 했는지 남긴다.
 * 책과 같이 로그로만 기록한다. (전용 로거 "audit" → 로그 수집기에서 따로 모을 수 있음, 17장)
 * 나중에 DB·외부 시스템에 쓰게 되더라도 suspend 함수라 호출하는 쪽은 바뀌지 않는다.
 */
@Service
class AuditLogService {
    private val log = LoggerFactory.getLogger("audit")

    suspend fun record(action: String, details: String) {
        log.info("[Audit] Action: {}, Details: {}", action, details)
    }
}
