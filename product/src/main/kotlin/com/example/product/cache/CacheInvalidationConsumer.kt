package com.example.product.cache

import com.example.product.config.CacheConfig.Companion.PRODUCTS
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.cache.CacheManager
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * 이벤트 기반 캐시 무효화 (wikidocs 13.05)
 *
 * Debezium(product-cache 커넥터)이 products 테이블의 커밋된 변경을 WAL 에서 읽어 cdc.product.public.products 로 보낸다.
 * 그 키({"id":1})로 Redis 의 products::1 을 지운다. 누가 바꿨는지(앱·DBA 의 SQL·배치)와 상관없이 DB 가 기준이다.
 *
 * 앱 자신의 변경은 @CacheEvict 가 커밋 직후 바로 지우고(관리자가 수정 직후 조회해도 새 값), 이 컨슈머는
 *  - 앱 밖에서 일어난 변경(DB 직접 수정 등)
 *  - 지운 직후 다른 요청이 커밋 전 옛 값을 다시 채워 넣는 경쟁 상태
 * 를 한 번 더 지워 잡는다. (값은 id 만 받는다: 커넥터의 column.include.list)
 *
 * 캐시는 Redis 하나를 모든 product 인스턴스가 공유하므로, 그룹 하나에서 한 번만 지우면 된다.
 */
@Component
class CacheInvalidationConsumer(
    cacheManager: CacheManager,
    private val jsonMapper: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val cache = requireNotNull(cacheManager.getCache(PRODUCTS))

    // earliest: product 가 멈춘 동안의 변경도 다시 떠서 지운다 (처음 기동 시 지난 이벤트를 다시 읽어도 지우기만 하므로 무해)
    @KafkaListener(topics = [TOPIC], groupId = GROUP_ID, properties = ["auto.offset.reset=earliest"])
    // 키·값은 바이트 그대로 받는다 (리스너 공통 설정의 역직렬화기, 08.04). 쓰는 것은 키({"id":N})뿐
    fun onProductChanged(record: ConsumerRecord<ByteArray?, ByteArray?>) {
        val productId = record.key()?.let { jsonMapper.readTree(it)["id"]?.asLong() }
        if (productId == null) {
            log.warn("Skipping CDC record without product id: key={}", record.key()?.decodeToString())
            return
        }
        // 트랜잭션 밖이라 바로 지운다. Redis 오류는 ErrorLoggingCacheWriter 가 로그만 (놓치면 TTL 까지)
        cache.evict(productId)
        log.atInfo().addKeyValue("productId", productId).log("Cache invalidated by CDC: products::{}", productId)
    }

    companion object {
        const val TOPIC = "cdc.product.public.products" // {topic.prefix}.{schema}.{table}
        const val GROUP_ID = "product-cache-invalidator"
    }
}
