package com.example.member.support

import com.example.member.TestcontainersConfiguration
import com.example.member.domain.Member
import com.example.member.domain.MemberRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.transaction.support.TransactionSynchronizationManager

/** 블로킹 JPA 를 코루틴에서 쓰는 다리 (12.03): IO 스레드에서, 트랜잭션 안에서 실행되는지 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class BlockingTransactionsTest(
    private val tx: BlockingTransactions,
    private val memberRepository: MemberRepository,
) : DescribeSpec({

    describe("write") {
        it("Dispatchers.IO 스레드에서 쓰기 트랜잭션으로 실행된다") {
            val (thread, active, readOnly) = tx.write {
                Triple(
                    Thread.currentThread().name,
                    TransactionSynchronizationManager.isActualTransactionActive(),
                    TransactionSynchronizationManager.isCurrentTransactionReadOnly(),
                )
            }
            thread shouldStartWith "DefaultDispatcher-worker" // 코루틴 IO 스레드 (Netty 이벤트 루프가 아님)
            active shouldBe true
            readOnly shouldBe false
        }

        it("블록에서 예외가 나면 롤백된다") {
            shouldThrow<IllegalStateException> {
                tx.write {
                    memberRepository.save(Member("rollback@email.com", "R", "Seoul", "hash"))
                    error("실패")
                }
            }
            memberRepository.findByEmail("rollback@email.com") shouldBe null
        }
    }

    describe("read") {
        it("읽기 전용 트랜잭션으로 실행된다") {
            tx.read { TransactionSynchronizationManager.isCurrentTransactionReadOnly() } shouldBe true
        }
    }
})
