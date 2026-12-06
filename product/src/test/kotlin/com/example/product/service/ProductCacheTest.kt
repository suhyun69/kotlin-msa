package com.example.product.service

import com.example.product.TestcontainersConfiguration
import com.example.product.api.ChangeStockRequest
import com.example.product.api.ProductRequest
import com.example.product.domain.Product
import com.example.product.domain.ProductRepository
import com.example.product.saga.OrderLineItem
import com.example.product.saga.PaymentCompletedEvent
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import jakarta.persistence.EntityNotFoundException
import org.springframework.aop.support.AopUtils
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cache.CacheManager
import org.springframework.context.annotation.Import
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/**
 * 상품 캐시 통합 테스트 (13.02): @Cacheable 이 실제 Redis(Testcontainers)에 저장·조회하고,
 * 상품이 바뀌면 커밋 뒤 캐시에서 지워지는지 확인한다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class ProductCacheTest(
    private val productService: ProductService,
    private val stockService: StockService,
    private val productRepository: ProductRepository,
    private val redis: StringRedisTemplate,
    private val transactionTemplate: TransactionTemplate,
    private val cacheManager: CacheManager,
    private val jdbc: JdbcTemplate,
) : DescribeSpec({

    fun product(stock: Int = 10): Long = productRepository.save(Product("키보드", "", 50_000, stock)).id!!

    fun cached(id: Long): String? = redis.opsForValue().get("products::$id")

    /** 서비스(@CacheEvict)를 거치지 않고 DB 만 바꾼다: DBA 가 SQL 로 직접 고친 상황 */
    fun changeStockInDbOnly(id: Long, stock: Int) = transactionTemplate.executeWithoutResult {
        jdbc.update("UPDATE products SET stock_quantity = ? WHERE id = ?", stock, id)
    }

    describe("@Cacheable 상품 조회") {
        it("kotlin-spring(all-open) 플러그인 덕분에 ProductService 는 open → CGLIB 프록시로 감싸져 캐시가 동작한다") {
            AopUtils.isCglibProxy(productService) shouldBe true
            java.lang.reflect.Modifier.isFinal(ProductService::class.java.modifiers) shouldBe false
            java.lang.reflect.Modifier.isFinal(ProductService::class.java.getMethod("getProduct", Long::class.java).modifiers) shouldBe false
        }

        it("처음 조회하면 Redis 'products::{id}' 에 JSON 으로 저장된다") {
            val id = product()
            cached(id).shouldBeNull()

            productService.getProduct(id).stockQuantity shouldBe 10

            val json = cached(id).shouldNotBeNull()
            json shouldContain "\"name\":\"키보드\""
            json shouldContain "\"stockQuantity\":10"
        }

        it("두 번째부터는 메서드(DB 조회)를 실행하지 않고 캐시 값을 돌려준다") {
            val id = product()
            productService.getProduct(id)

            // Redis 의 값을 바꿔 두면 그 값이 나온다 → DB 가 아닌 캐시에서 읽음
            redis.opsForValue().set("products::$id", cached(id)!!.replace("\"stockQuantity\":10", "\"stockQuantity\":3"))
            productService.getProduct(id).stockQuantity shouldBe 3
        }

        it("products 캐시는 기본 TTL(5분)이 아닌 캐시별 TTL(10분)로 저장된다 (13.03)") {
            val id = product()
            productService.getProduct(id)

            val ttl = redis.getExpire("products::$id", TimeUnit.SECONDS)
            (ttl in 540..600) shouldBe true
        }

        it("설정하지 않은 캐시 이름은 만들지 않는다 (기본 JDK 직렬화 캐시가 조용히 생기지 않음)") {
            cacheManager.getCache("unknown").shouldBeNull()
            cacheManager.getCache("products").shouldNotBeNull()
        }

        it("없는 상품(예외)은 캐시하지 않는다") {
            shouldThrow<EntityNotFoundException> { productService.getProduct(999_999) }
            cached(999_999).shouldBeNull()
        }
    }

    describe("변경 시 캐시 무효화") {
        it("관리자 정보 수정·재고 변경 후에는 캐시를 지워 새 값을 읽는다") {
            val id = product()
            productService.getProduct(id)

            productService.changeStock(id, ChangeStockRequest(7))
            cached(id).shouldBeNull()
            productService.getProduct(id).stockQuantity shouldBe 7

            productService.updateProduct(id, ProductRequest("무선 키보드", "", 60_000))
            productService.getProduct(id).price shouldBe 60_000
        }

        it("트랜잭션 안에서는 지우지 않고 커밋 뒤에 지운다 (transactionAware)") {
            val id = product()
            productService.getProduct(id)

            transactionTemplate.executeWithoutResult {
                productService.changeStock(id, ChangeStockRequest(1))
                cached(id).shouldNotBeNull() // 아직 커밋 전: 롤백될 수도 있으므로 캐시는 그대로
            }
            cached(id).shouldBeNull()
        }

        it("롤백되면 캐시를 지우지 않는다") {
            val id = product()
            productService.getProduct(id)

            transactionTemplate.executeWithoutResult { status ->
                productService.changeStock(id, ChangeStockRequest(1))
                status.setRollbackOnly()
            }
            cached(id).shouldNotBeNull()
            productService.getProduct(id).stockQuantity shouldBe 10
        }

        it("앱을 거치지 않은 DB 변경도 CDC(Debezium → Kafka) 이벤트로 캐시를 지운다 (13.05)") {
            val id = product()
            productService.getProduct(id)

            changeStockInDbOnly(id, 3) // @CacheEvict 가 불리지 않는 변경

            eventually(30.seconds) { cached(id).shouldBeNull() }
            productService.getProduct(id).stockQuantity shouldBe 3
        }

        it("SAGA 재고 차감도 차감한 상품들의 캐시를 지운다") {
            val a = product(stock = 10)
            val b = product(stock = 10)
            productService.getProduct(a)
            productService.getProduct(b)

            stockService.decreaseStockForOrder(PaymentCompletedEvent(9001, 7, listOf(OrderLineItem(a, 2), OrderLineItem(b, 3))))

            cached(a).shouldBeNull()
            cached(b).shouldBeNull()
            productService.getProduct(a).stockQuantity shouldBe 8
            productService.getProduct(b).stockQuantity shouldBe 7
        }
    }
})
