package com.matoo.user.application.service

import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.adapter.out.persistence.user.UserEntity
import com.matoo.user.adapter.out.persistence.user.UserJpaRepository
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.repository.findByIdOrNull
import org.springframework.test.context.ActiveProfiles
import java.time.Instant
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * user 모듈의 실제 SpringTxExecutor 배선·롤백 end-to-end 증명 — board PostDeleteAtomicityTest 의 user 대응.
 *
 * UserModuleConfig 가 @Import 한 TxSupportConfig 로 생성된 TxExecutor 빈이 실제
 * PlatformTransactionManager 를 사용하며, tx 블록 안의 JPA 쓰기가 블록이 예외로 종료되면
 * 롤백되고 정상 종료되면 커밋됨을 H2 로 증명한다. 이로써 user 컨텍스트에서도
 * 트랜잭션 경계가 서비스(프로그래매틱 tx)에서 실제로 작동함이 확인된다.
 *
 * DB 는 공용 test 프로파일(application-test.yml, H2 PostgreSQL 모드, Flyway/Eureka off,
 * ddl-auto create-drop)을 재사용한다(msa-testing 오프라인 규약).
 */
@SpringBootTest
@ActiveProfiles("test")
class UserTxRollbackTest {
    class BoomException : RuntimeException("write then boom")

    @Autowired
    lateinit var txExecutor: TxExecutor

    @Autowired
    lateinit var userJpaRepository: UserJpaRepository

    private fun newUser(
        userId: String,
        email: String,
    ) = UserEntity(
        userId = userId,
        email = email,
        name = null,
        password = "enc:pw",
        createdAt = Instant.now(),
    )

    @Test
    fun `a JPA write inside tx is rolled back when the block throws`() {
        val userId = "tx-rollback-user-1"
        assertNull(userJpaRepository.findByIdOrNull(userId), "precondition: user must be absent")

        assertFailsWith<BoomException> {
            runBlocking {
                txExecutor.tx {
                    userJpaRepository.save(newUser(userId, "rollback@example.com"))
                    userJpaRepository.flush() // 커밋 전에 INSERT 를 DB 로 표면화한 뒤 예외 → 롤백 대상.
                    throw BoomException()
                }
            }
        }

        assertNull(
            userJpaRepository.findByIdOrNull(userId),
            "the user written inside the tx must be rolled back on failure",
        )
    }

    @Test
    fun `a JPA write inside tx is committed when the block succeeds`() {
        val userId = "tx-commit-user-1"

        runBlocking {
            txExecutor.tx { userJpaRepository.save(newUser(userId, "commit@example.com")) }
        }

        assertNotNull(
            userJpaRepository.findByIdOrNull(userId),
            "a successful tx must commit the user",
        )
    }
}
