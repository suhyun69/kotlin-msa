package com.example.product.config

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.dao.QueryTimeoutException
import org.springframework.data.redis.cache.RedisCacheWriter

class ErrorLoggingCacheWriterTest : DescribeSpec({
    val key = "1".toByteArray()

    describe("Redis 쓰기 실패") {
        it("저장·삭제 실패는 예외 대신 로그로 끝난다 (커밋된 요청이 500 이 되지 않음)") {
            val delegate = mockk<RedisCacheWriter> {
                every { put(any(), any(), any(), any()) } throws QueryTimeoutException("Redis command timed out")
                every { evict(any(), any()) } throws QueryTimeoutException("Redis command timed out")
                every { evictIfPresent(any(), any()) } throws QueryTimeoutException("Redis command timed out")
            }
            val writer = ErrorLoggingCacheWriter(delegate)

            writer.put("products", key, "{}".toByteArray(), null)
            writer.evict("products", key)
            writer.evictIfPresent("products", key) shouldBe false
        }

        it("읽기는 그대로 위임한다 (실패 처리는 CacheErrorHandler)") {
            val delegate = mockk<RedisCacheWriter> { every { get("products", key) } returns "{}".toByteArray() }

            ErrorLoggingCacheWriter(delegate).get("products", key)!!.decodeToString() shouldBe "{}"
        }
    }
})
