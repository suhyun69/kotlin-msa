package com.example.product.service

import com.example.product.domain.ProductRepository
import com.example.product.domain.StockDeduction
import com.example.product.domain.StockDeductionRepository
import com.example.product.saga.PaymentCompletedEvent
import com.example.product.saga.StockDecreaseFailedEvent
import com.example.product.saga.StockDecreasedEvent
import org.slf4j.LoggerFactory
import com.example.product.config.CacheConfig.Companion.PRODUCTS
import org.springframework.cache.CacheManager
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** 주문 SAGA 의 재고 차감 (10.05) */
@Service
class StockService(
    private val productRepository: ProductRepository,
    private val stockDeductionRepository: StockDeductionRepository,
    private val eventPublisher: ApplicationEventPublisher, // SAGA 이벤트 → 같은 트랜잭션으로 outbox 기록 (11.04)
    private val cacheManager: CacheManager, // 상품 여러 개의 재고가 바뀌므로 @CacheEvict(키 하나) 대신 직접 지운다 (13.02)
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * 주문의 모든 상품 재고를 차감한다. 하나라도 차감할 수 없으면 아무것도 차감하지 않는다 (전부 아니면 전무).
     * - 성공 → StockDecreasedEvent (order 가 주문 확정)
     * - 실패(재고 부족, 판매 중지, 상품 없음) → StockDecreaseFailedEvent (payment 환불, order 취소)
     *
     * 재고 부족은 "비즈니스 실패"라 예외로 재시도하지 않고 실패 이벤트로 끝낸다. (재시도해도 결과가 같음)
     * 멱등성: 처리 결과(stock_deductions)를 같은 트랜잭션에 남기고, 이미 있으면 건너뛴다.
     */
    @Transactional
    fun decreaseStockForOrder(event: PaymentCompletedEvent) {
        if (stockDeductionRepository.existsById(event.orderId)) {
            log.warn("Stock for orderId {} already processed. Skipping.", event.orderId)
            return
        }
        // 같은 상품이 여러 줄이면 합친다
        val quantities = event.orderLines.groupBy({ it.productId }, { it.quantity }).mapValues { it.value.sum() }
        val products = productRepository.findAllForUpdate(quantities.keys).associateBy { it.id!! }

        val failures = quantities.mapNotNull { (productId, quantity) ->
            val product = products[productId] ?: return@mapNotNull "상품을 찾을 수 없습니다: $productId"
            runCatching { product.checkDecreasable(quantity) }.exceptionOrNull()?.message
        }
        if (failures.isNotEmpty()) {
            val reason = failures.joinToString(", ")
            stockDeductionRepository.save(StockDeduction.failed(event.orderId, reason))
            eventPublisher.publishEvent(StockDecreaseFailedEvent(event.orderId, event.memberId, reason, event.orderLines))
            log.atWarn().addKeyValue("orderId", event.orderId).addKeyValue("reason", reason)
                .log("Stock decrease failed for orderId: {} ({})", event.orderId, reason)
            return
        }
        quantities.forEach { (productId, quantity) -> products.getValue(productId).decreaseStock(quantity) }
        // 캐시의 재고도 지운다. transactionAware 캐시라 실제 삭제는 커밋 뒤 (Redis 오류는 ErrorLoggingCacheWriter 가 로그만)
        cacheManager.getCache(PRODUCTS)?.let { cache -> quantities.keys.forEach(cache::evict) }
        stockDeductionRepository.save(StockDeduction.decreased(event.orderId))
        eventPublisher.publishEvent(StockDecreasedEvent(event.orderId, event.memberId))
        // 구조화된 로그 (17.01): productIds 는 JSON 배열 필드로
        log.atInfo().addKeyValue("orderId", event.orderId).addKeyValue("productIds", quantities.keys.toList())
            .log("Stock decreased for orderId: {}", event.orderId)
    }
}
