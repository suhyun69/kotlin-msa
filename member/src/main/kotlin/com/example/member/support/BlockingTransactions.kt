package com.example.member.support

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

/**
 * 블로킹 JPA 를 코루틴에서 쓰기 위한 다리 (12.03, R2DBC 로 바꾸는 12.04 전까지)
 *
 * WebFlux 는 적은 수의 이벤트 루프 스레드(Netty)로 모든 요청을 처리한다. 여기서 JDBC 처럼 스레드를 붙잡는 호출을 하면
 * 그동안 다른 요청을 전혀 처리하지 못한다. 그래서 DB 작업은 블로킹용 스레드 풀(Dispatchers.IO)로 옮겨 실행하고,
 * 코루틴은 결과가 올 때까지 스레드를 놓고 기다린다(suspend).
 *
 * @Transactional 은 suspend 함수에 쓸 수 없다 (JPA 트랜잭션은 스레드에 묶이는데, 코루틴은 중간에 스레드가 바뀔 수 있음).
 * 그래서 한 스레드 안에서 끝나는 블록을 TransactionTemplate 으로 감싼다.
 */
@Component
class BlockingTransactions(
    transactionManager: PlatformTransactionManager,
) {
    private val writeTx = TransactionTemplate(transactionManager)
    private val readTx = TransactionTemplate(transactionManager).apply { isReadOnly = true }

    /** 쓰기 트랜잭션: [block] 은 IO 스레드 하나에서 한 트랜잭션으로 실행된다 */
    suspend fun <T> write(block: () -> T): T = withContext(Dispatchers.IO) { writeTx.execute { block() } as T }

    /** 읽기 전용 트랜잭션 */
    suspend fun <T> read(block: () -> T): T = withContext(Dispatchers.IO) { readTx.execute { block() } as T }
}
