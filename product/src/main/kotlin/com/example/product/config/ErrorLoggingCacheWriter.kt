package com.example.product.config

import org.slf4j.LoggerFactory
import org.springframework.data.redis.cache.CacheStatisticsCollector
import org.springframework.data.redis.cache.RedisCacheWriter
import java.time.Duration

/**
 * Redis 캐시 쓰기(저장·삭제) 실패를 예외 대신 로그로 남긴다. 읽기는 그대로 위임 (실패는 LoggingCacheErrorHandler)
 *
 * transactionAware 캐시는 저장·삭제를 커밋 뒤(afterCommit)에 실행하는데, 그 시점의 예외는 CacheErrorHandler 를 거치지 않고
 * 그대로 호출자에게 올라가 "DB 는 이미 커밋됐는데 500" 이 된다. 캐시는 부가 기능이므로 여기서 삼키고 로그를 남긴다.
 * (지우기에 실패하면 TTL 까지 옛 값이 남을 수 있으므로 error 로그)
 */
class ErrorLoggingCacheWriter(private val delegate: RedisCacheWriter) : RedisCacheWriter by delegate {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun put(name: String, key: ByteArray, value: ByteArray, ttl: Duration?) =
        guard("put", name, Unit) { delegate.put(name, key, value, ttl) }

    override fun putIfAbsent(name: String, key: ByteArray, value: ByteArray, ttl: Duration?): ByteArray? =
        guard("putIfAbsent", name, null) { delegate.putIfAbsent(name, key, value, ttl) }

    override fun evict(name: String, key: ByteArray) =
        guard("evict", name, Unit) { delegate.evict(name, key) }

    override fun evictIfPresent(name: String, key: ByteArray): Boolean =
        guard("evict", name, false) { delegate.evictIfPresent(name, key) }

    override fun clear(name: String, pattern: ByteArray) =
        guard("clear", name, Unit) { delegate.clear(name, pattern) }

    override fun withStatisticsCollector(cacheStatisticsCollector: CacheStatisticsCollector): RedisCacheWriter =
        ErrorLoggingCacheWriter(delegate.withStatisticsCollector(cacheStatisticsCollector))

    private fun <T> guard(op: String, name: String, fallback: T, block: () -> T): T =
        try {
            block()
        } catch (e: RuntimeException) {
            if (op == "put" || op == "putIfAbsent") {
                log.warn("Cache {} failed (cache={}): {}", op, name, e.toString())
            } else {
                log.error("Cache {} failed (cache={}): {} → TTL 까지 옛 값이 남을 수 있음", op, name, e.toString())
            }
            fallback
        }
}
