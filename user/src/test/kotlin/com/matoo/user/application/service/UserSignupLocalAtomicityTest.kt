package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.PasswordReset
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.provider.Provider
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.User
import com.matoo.user.support.FakeUploadedPhotos
import com.matoo.user.support.RecordingTermsPort
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Checks that signupLocal is atomic (one tx): plan 2.4 / 2.6, chapter 5.
 *
 * Checks deterministically at the contract level that check-then-act (findByEmail + save) runs inside one tx block, lookup then save,
 * that a save failure is not swallowed but propagates out of the tx block, and that a DataIntegrityViolationException
 * is handled by the catch outside the tx with a separate readTx (existsByEmail).
 *
 * Without infrastructure: fake ports plus a RecordingTxExecutor that logs tx/readTx entry and exit and port calls
 * in one event log prove "run together in one block" by event order.
 */
class UserSignupLocalAtomicityTest {
    /** Records tx/readTx call counts and entry/exit, but runs the block synchronously (no-op boundary). */
    private class RecordingTxExecutor(
        private val events: MutableList<String>,
    ) : TxExecutor {
        var txCount = 0
        var readTxCount = 0

        override suspend fun <T> tx(block: () -> T): T {
            txCount++
            events.add("tx{")
            try {
                return block()
            } finally {
                events.add("}tx")
            }
        }

        override suspend fun <T> readTx(block: () -> T): T {
            readTxCount++
            events.add("readTx{")
            try {
                return block()
            } finally {
                events.add("}readTx")
            }
        }
    }

    private class FakePasswordEncoder : PasswordEncoder {
        override fun encode(rawPassword: CharSequence?): String = "enc:$rawPassword"

        override fun matches(
            rawPassword: CharSequence?,
            encodedPassword: String?,
        ): Boolean = encodedPassword == "enc:$rawPassword"
    }

    /** Fake that records port calls in events. onSave can inject an exception on save. */
    private class FakePorts(
        private val events: MutableList<String>,
        private val existing: User? = null,
        private val existsByEmailResult: Boolean = false,
        private val onSave: (() -> Unit)? = null,
    ) : UserQueryPort,
        UserCommandPort {
        override fun lockActive(userId: IdType): Boolean = true

        override fun verifyEmail(
            userId: IdType,
            at: Instant,
        ): Boolean = error("not used")

        override fun unlinkIdentity(
            userId: IdType,
            provider: com.matoo.user.domain.model.provider.ProviderKey,
        ): Boolean = false

        val saved = mutableListOf<User>()

        override fun findByIdentity(
            provider: com.matoo.user.domain.model.provider.ProviderKey,
            providerUid: String,
        ): User? = null

        override fun findByEmail(email: String): User? {
            events.add("findByEmail")
            return existing?.takeIf { it.email == email }
        }

        override fun findById(id: IdType): User? = null

        override fun existsActiveAdmin(): Boolean = false

        override fun hasAnyUser(): Boolean = false

        override fun existsByEmail(email: String): Boolean {
            events.add("existsByEmail")
            return existsByEmailResult
        }

        override fun findRestorable(
            email: String,
            since: java.time.Instant,
        ): Restorable? = null

        override fun save(data: User): User {
            events.add("save")
            onSave?.invoke()
            return data.also { saved.add(it) }
        }

        override fun deleteById(id: IdType): Boolean = false

        override fun updateProfile(
            userId: IdType,
            nickname: String?,
            locale: SupportedLocale?,
        ): Boolean = false

        override fun republishAfter(
            after: IdType?,
            limit: Int,
        ): IdType? = null

        override fun restoreWithdrawn(
            userId: IdType,
            since: java.time.Instant,
        ): Boolean = false

        override fun purgeWithdrawnBefore(
            cutoff: java.time.Instant,
            limit: Int,
        ): Int = 0

        override fun resetPassword(
            userId: IdType,
            oldHash: String,
            newHash: String,
            at: Instant,
        ): PasswordReset? = null

        override fun grantAdmin(userId: IdType): Int = 1

        override fun updatePassword(
            userId: IdType,
            oldHash: String,
            newHash: String,
            changedAt: Instant?,
        ) = false
    }

    private fun command(email: String = "fresh@example.com") = LocalSignupCommand(email = email, password = "secret12!", name = "kim")

    private fun existingLocalUser(email: String) =
        User.retrieve(
            userId = "u-existing",
            email = email,
            password = "enc:ORIGINAL",
            name = null,
            createdAt = Instant.now(),
            providers = setOf(Provider(providerId = "p-1", providerKey = ProviderKey.LOCAL, providerUid = "u-existing")),
        )

    @Test
    fun `signupLocal runs findByEmail and save inside a single write tx in order`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        val ports = FakePorts(events)
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx, RecordingTermsPort(), FakeUploadedPhotos())

        val member = runBlocking { service.signupLocal(command()) }

        assertEquals(command().name, member.nickname)
        assertEquals(1, tx.txCount, "check-then-act must open exactly one write tx")
        assertEquals(0, tx.readTxCount, "happy path opens no read tx")
        // Lookup and save must run in the same tx block, lookup first (atomicity boundary).
        assertEquals(listOf("tx{", "findByEmail", "save", "}tx"), events)
        assertEquals(1, ports.saved.size)
    }

    @Test
    fun `signupLocal rejects an existing email inside the tx block without saving`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        val ports = FakePorts(events, existing = existingLocalUser("taken@example.com"))
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx, RecordingTermsPort(), FakeUploadedPhotos())

        val ex =
            assertFailsWith<DomainException> {
                runBlocking { service.signupLocal(command(email = "taken@example.com")) }
            }

        assertEquals(ErrorCode.CONFLICT, ex.errorCode)
        assertEquals(1, tx.txCount)
        // The conflict happens in the tx block right after findByEmail, and save does not run (no partial commit).
        assertEquals(listOf("tx{", "findByEmail", "}tx"), events)
        assertTrue(ports.saved.isEmpty())
    }

    @Test
    fun `signupLocal propagates a generic save failure out of the tx block`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        val ports = FakePorts(events, onSave = { throw IllegalStateException("db down") })
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx, RecordingTermsPort(), FakeUploadedPhotos())

        val thrown =
            assertFailsWith<IllegalStateException> {
                runBlocking { service.signupLocal(command()) }
            }

        assertEquals("db down", thrown.message)
        assertEquals(1, tx.txCount)
        assertEquals(0, tx.readTxCount, "a generic failure must not trigger the recovery readTx")
        // The exception is not swallowed and leaves the tx block (finally records }tx -> triggers a rollback in the real implementation).
        assertEquals(listOf("tx{", "findByEmail", "save", "}tx"), events)
    }

    @Test
    fun `signupLocal maps a unique-violation on save to CONFLICT via a separate readTx`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        // race: another tx commits first -> unique violation at flush-at-commit. If the re-query existsByEmail=true, CONFLICT.
        val ports =
            FakePorts(
                events,
                existsByEmailResult = true,
                onSave = { throw DataIntegrityViolationException("unique violation") },
            )
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx, RecordingTermsPort(), FakeUploadedPhotos())

        val ex =
            assertFailsWith<DomainException> {
                runBlocking { service.signupLocal(command()) }
            }

        assertEquals(ErrorCode.CONFLICT, ex.errorCode)
        assertTrue(ex.message?.contains("ACCOUNT_RECOVERY_REQUIRED") == true)
        assertEquals(1, tx.txCount)
        assertEquals(1, tx.readTxCount)
        // The translation happens in the catch outside the tx, and the re-query in a separate readTx independent of the rolled-back
        // session (plan 2.6).
        assertEquals(
            listOf("tx{", "findByEmail", "save", "}tx", "readTx{", "existsByEmail", "}readTx"),
            events,
        )
    }

    @Test
    fun `signupLocal rethrows the unique-violation when the email is not actually present`() {
        val events = mutableListOf<String>()
        val tx = RecordingTxExecutor(events)
        // A violation occurred but the re-query finds nothing (another constraint and so on), so the original exception is rethrown.
        val ports =
            FakePorts(
                events,
                existsByEmailResult = false,
                onSave = { throw DataIntegrityViolationException("some other violation") },
            )
        val service = UserApplicationService(ports, ports, FakePasswordEncoder(), tx, RecordingTermsPort(), FakeUploadedPhotos())

        assertFailsWith<DataIntegrityViolationException> {
            runBlocking { service.signupLocal(command()) }
        }
        assertEquals(1, tx.txCount)
        assertEquals(1, tx.readTxCount)
    }
}
