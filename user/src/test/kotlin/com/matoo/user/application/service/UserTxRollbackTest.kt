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
 * End-to-end proof of the real SpringTxExecutor wiring and rollback in the user module, the user counterpart of board's
 * PostDeleteAtomicityTest.
 *
 * Proves on H2 that the TxExecutor bean created by TxSupportConfig, which UserModuleConfig @Imports, uses the real
 * PlatformTransactionManager, and that JPA writes in a tx block roll back when the block ends with an exception
 * and commit when it ends normally. This confirms that in the user context too
 * the transaction boundary really works from the service (programmatic tx).
 *
 * The database reuses the shared test profile (application-test.yml; H2 PostgreSQL mode, Flyway off,
 * ddl-auto create-drop) (the msa-testing offline convention).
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
        name = "member",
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
                    userJpaRepository.flush() // surface the INSERT to the database before commit, then throw -> rolled back.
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
