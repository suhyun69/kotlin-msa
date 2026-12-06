package com.example.order.config

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.stereotype.Component
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 요청-응답 흐름과 무관한 백그라운드 코루틴을 실행하는 애플리케이션 범위의 CoroutineScope (12.03)
 *
 * 책처럼 서비스마다 `CoroutineScope(Dispatchers.IO)`를 직접 만들면, 앱이 종료돼도 실행 중인 작업을 모른 채 끊기고
 * 한 작업의 예외가 스코프 전체를 취소해 이후 launch 가 조용히 무시된다. 그래서 스코프를 Bean 하나로 두고:
 * - SupervisorJob: 자식 하나가 실패해도 다른 자식·스코프는 그대로
 * - CoroutineExceptionHandler: launch 의 예외를 삼키지 않고 로그로 남김
 * - 앱 종료 시(destroy) 실행 중인 작업을 [shutdownTimeout] 만큼 기다렸다가 취소
 */
@Component
class ApplicationCoroutineScope : CoroutineScope, DisposableBean {

    /** 종료 시 실행 중인 작업을 기다리는 최대 시간 */
    internal var shutdownTimeout: Duration = 5.seconds

    private val log = LoggerFactory.getLogger(javaClass)
    private val job = SupervisorJob()

    override val coroutineContext: CoroutineContext =
        job + Dispatchers.IO + CoroutineName("order-background") +
            CoroutineExceptionHandler { context, e -> log.error("Background coroutine {} failed", context[CoroutineName]?.name, e) }

    override fun destroy() {
        runBlocking {
            val finished = withTimeoutOrNull(shutdownTimeout) { job.children.toList().joinAll() }
            if (finished == null) log.warn("Background coroutines did not finish in {}. Cancelling.", shutdownTimeout)
        }
        cancel()
    }
}
