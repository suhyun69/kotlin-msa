package com.example.product.config

import com.example.product.api.ProductResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer
import org.springframework.cache.Cache
import org.springframework.cache.annotation.CachingConfigurer
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cache.interceptor.CacheErrorHandler
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.cache.RedisCacheWriter
import org.springframework.data.redis.connection.RedisConnectionFactory
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair
import tools.jackson.databind.json.JsonMapper
import java.time.Duration

/**
 * Spring Cache 추상화 + Redis 구현 (wikidocs 13.02)
 *
 * 서비스 코드는 @Cacheable·@CacheEvict 만 알고 Redis 를 모른다. 구현 선택·직렬화·TTL 은 여기와 설정(spring.cache.*)에서.
 */
@Configuration
@EnableCaching // 캐시 기능 활성화 (@Cacheable 등을 처리하는 AOP 프록시를 만든다)
class CacheConfig : CachingConfigurer {

    /**
     * products 캐시: 값은 JSON (ProductResponse 타입으로 고정)
     * - 기본 JDK 직렬화는 Serializable 이 필요하고(코틀린 data class 는 아님) 사람이 읽을 수 없다.
     * - 타입 정보를 JSON 에 넣는 범용 직렬화(@class) 대신 캐시마다 타입을 정해, 역직렬화 대상 클래스를 제한한다.
     * transactionAware: 넣기·지우기를 DB 커밋 뒤로 미룬다. (커밋 전에 지우면 그 사이 다른 요청이 옛 값을 다시 캐시할 수 있고,
     *   롤백돼도 이미 지워/바꿔 버림)
     * immediateWrites: Spring Data Redis 4 는 기본으로 저장·삭제를 비동기로 보내고 실패를 조용히 버린다.
     *   삭제가 끝난 뒤 응답하고, 실패하면 로그가 남도록 동기로 쓴다. (ErrorLoggingCacheWriter)
     * 캐시별 설정 (13.03): 기본값(spring.cache.redis.*: TTL 5분, null 저장 안 함, 키 접두사)을 바탕으로 캐시마다 TTL·값 타입을 정한다.
     *   여기 등록하지 않은 이름은 쓰지 못하게 한다 (disableCreateOnMissingCache): 오타나 설정을 빠뜨린 캐시가
     *   기본 JDK 직렬화로 조용히 만들어지는 대신 'Cannot find cache named ...' 로 바로 드러난다.
     */
    @Bean
    fun productCacheCustomizer(
        connectionFactory: RedisConnectionFactory,
        jsonMapper: JsonMapper, // Boot 가 만든 매퍼 (Kotlin 모듈 포함)
        @Value("\${cache.ttl.products:10m}") ttl: Duration, // 만료: 무효화를 놓쳐도 이 시간 뒤에는 DB 값으로
    ) = RedisCacheManagerBuilderCustomizer { builder ->
        builder
            .cacheWriter(ErrorLoggingCacheWriter(RedisCacheWriter.create(connectionFactory) { it.immediateWrites() }))
            .withCacheConfiguration(
                PRODUCTS,
                builder.cacheDefaults() // Boot 가 spring.cache.redis.* 로 만든 기본 설정
                    .entryTtl(ttl)
                    .serializeValuesWith(SerializationPair.fromSerializer(JacksonJsonRedisSerializer(jsonMapper, ProductResponse::class.java))),
            )
            .disableCreateOnMissingCache()
            .transactionAware()
    }

    /**
     * 캐시는 '있으면 빠른' 부가 기능: Redis 가 죽어도 상품 API 는 DB 로 계속 응답해야 한다.
     * 기본 핸들러는 예외를 그대로 던져 조회까지 실패시키므로, 로그만 남기고 캐시가 없는 것처럼 진행한다.
     */
    override fun errorHandler(): CacheErrorHandler = LoggingCacheErrorHandler()

    companion object {
        const val PRODUCTS = "products"
    }
}

class LoggingCacheErrorHandler : CacheErrorHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun handleCacheGetError(e: RuntimeException, cache: Cache, key: Any) =
        log.warn("Cache get failed (cache={}, key={}): {} → DB 조회", cache.name, key, e.toString())

    override fun handleCachePutError(e: RuntimeException, cache: Cache, key: Any, value: Any?) =
        log.warn("Cache put failed (cache={}, key={}): {}", cache.name, key, e.toString())

    override fun handleCacheEvictError(e: RuntimeException, cache: Cache, key: Any) =
        log.error("Cache evict failed (cache={}, key={}): {} → TTL 까지 옛 값이 남을 수 있음", cache.name, key, e.toString())

    override fun handleCacheClearError(e: RuntimeException, cache: Cache) =
        log.error("Cache clear failed (cache={}): {}", cache.name, e.toString())
}
