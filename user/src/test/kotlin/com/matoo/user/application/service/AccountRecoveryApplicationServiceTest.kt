package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.notification.EmailMessage
import com.matoo.user.domain.model.recovery.RecoveryCode
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * AccountRecoveryApplicationService unit test (no infrastructure, fake ports).
 *
 * Main checks:
 * - A request issues and sends a code only for withdrawn accounts, and is a uniform no-op for missing or active accounts (prevents
 * account enumeration).
 * - A submit handles the expired / wrong code / too many attempts / success paths, and every failure is the same DomainException
 * (BAD_REQUEST).
 * - A successful submit restores (withdrawal use case) + clear (single use); too many attempts invalidates the code, then fails,
 *   and the attempt count survives a new code.
 */
class AccountRecoveryApplicationServiceTest {
    private class FakeUserQueryPort(
        private val deletedByEmail: Map<String, IdType> = emptyMap(),
    ) : UserQueryPort {
        val restored = mutableListOf<IdType>()

        override fun findById(id: IdType): User? = null

        override fun findByIdentity(
            provider: com.matoo.user.domain.model.provider.ProviderKey,
            providerUid: String,
        ): User? = null

        override fun findByEmail(email: String): User? = null

        override fun existsActiveAdmin(): Boolean = false

        override fun hasAnyUser(): Boolean = false

        override fun existsByEmail(email: String): Boolean = false

        override fun findRestorable(
            email: String,
            since: Instant,
        ): Restorable? = deletedByEmail[email]?.let { Restorable(it, SupportedLocale.EN) }
    }

    private class FakeRecoveryCodeStore(
        private var storedHash: String? = null,
        private val throwOnIssue: Boolean = false,
    ) : RecoveryCodeStorePort {
        val issued = mutableListOf<Pair<String, String>>()
        var attempts = 0L
        val invalidated = mutableListOf<String>()

        var maxAttempts = 5L

        override suspend fun issue(
            email: String,
            codeHash: String,
        ): Boolean {
            if (throwOnIssue) error("redis down")
            if (attempts >= maxAttempts) return false
            issued.add(email to codeHash)
            storedHash = codeHash
            return true
        }

        override suspend fun find(email: String): String? = storedHash

        override suspend fun incrementAttempts(email: String): Long = ++attempts

        override suspend fun invalidate(email: String) {
            invalidated.add(email)
            storedHash = null
        }

        override suspend fun consume(
            email: String,
            codeHash: String,
        ): Boolean = false

        val cleared = mutableListOf<String>()

        override suspend fun clear(email: String) {
            cleared.add(email)
            storedHash = null
            attempts = 0
        }
    }

    private class RecordingEmailUseCase(
        private val throwOnRecoveryMail: Boolean = false,
    ) : EmailUseCase {
        val sent = mutableListOf<Pair<String, String>>()
        val locales = mutableListOf<SupportedLocale>()

        override suspend fun send(message: EmailMessage) = Unit

        override suspend fun sendCommentNotificationMail(
            to: String,
            locale: SupportedLocale,
            receiverName: String,
            commenterName: String,
            postUrl: String,
        ) = Unit

        override suspend fun sendPasswordResetMail(
            to: String,
            locale: SupportedLocale,
            code: String,
        ) = Unit

        override suspend fun sendPasswordChangedMail(
            to: String,
            locale: SupportedLocale,
        ) = Unit

        override suspend fun sendLocalLinkCodeMail(
            to: String,
            locale: SupportedLocale,
            code: String,
        ) = error("not used")

        override suspend fun sendLocalLinkedMail(
            to: String,
            locale: SupportedLocale,
        ) = error("not used")

        override suspend fun sendEmailVerificationMail(
            to: String,
            locale: SupportedLocale,
            link: String,
        ) = error("not used")

        override suspend fun sendAccountRecoveryMail(
            to: String,
            locale: SupportedLocale,
            code: String,
        ) {
            if (throwOnRecoveryMail) error("smtp down")
            sent.add(to to code)
            locales.add(locale)
        }
    }

    private val properties = RecoveryProperties(codeLength = 8, ttlSeconds = 600, maxAttempts = 5)

    // Restores every member it is asked to, recording them on the query fake.
    private class FakeWithdrawal(
        private val query: FakeUserQueryPort,
    ) : WithdrawalUseCase {
        override suspend fun withdraw(userId: IdType) = Unit

        override suspend fun restore(userId: IdType): Boolean = query.restored.add(userId)

        override suspend fun findRestorable(email: String): Restorable? = query.findRestorable(email, Instant.EPOCH)

        override suspend fun purgeWithdrawn(): Int = 0
    }

    private fun service(
        query: FakeUserQueryPort,
        store: RecoveryCodeStorePort,
        email: EmailUseCase,
    ) = AccountRecoveryApplicationService(
        recoveryCodeStorePort = store,
        emailUseCase = email,
        withdrawalUseCase = FakeWithdrawal(query),
        recoveryProperties = properties,
        // Unconfined: lets the fire-and-forget issue/send branch finish synchronously in the test
        // (the fake ports never really suspend, so the launch block ends at once).
        codeMailTasks = CodeMailTasks(CoroutineScope(Dispatchers.Unconfined)),
    )

    // ---- requestRecovery ----

    @Test
    fun `request issues a code and sends mail when a deleted account exists`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore()
            val email = RecordingEmailUseCase()

            service(query, store, email).requestRecovery("gone@example.test")

            assertEquals(1, store.issued.size, "a code must be issued for a deleted account")
            assertEquals(1, email.sent.size, "a recovery mail must be sent")
            assertEquals("gone@example.test", email.sent.single().first)
            assertEquals(listOf(SupportedLocale.EN), email.locales, "in the language of the member")
            // The plain issued code goes out by email, and the stored value must be its hash.
            val (_, storedHash) = store.issued.single()
            val sentCode = email.sent.single().second
            assertEquals(storedHash, RecoveryCode.hash(sentCode))
        }

    @Test
    fun `request is a uniform no-op for an unknown or active account`() =
        runBlocking {
            val query = FakeUserQueryPort() // no withdrawn account (missing and active behave the same)
            val store = FakeRecoveryCodeStore()
            val email = RecordingEmailUseCase()

            service(query, store, email).requestRecovery("active@example.test")

            assertTrue(store.issued.isEmpty(), "no code for a non-deleted account")
            assertTrue(email.sent.isEmpty(), "no mail — enumeration prevention")
        }

    @Test
    fun `request stays uniform even when mail sending fails`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore()
            val email = RecordingEmailUseCase(throwOnRecoveryMail = true)

            // A send failure does not throw outward (the uniform response is kept).
            service(query, store, email).requestRecovery("gone@example.test")

            assertEquals(1, store.issued.size)
        }

    // ---- confirmRecovery ----

    @Test
    fun `confirm restores the account and consumes the code on a valid submission`() =
        runBlocking {
            val validCode = "ABCD1234"
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore(storedHash = RecoveryCode.hash(validCode))
            val email = RecordingEmailUseCase()

            service(query, store, email).confirmRecovery("gone@example.test", validCode)

            assertEquals(listOf("user-gone"), query.restored, "the account must be restored")
            assertEquals(listOf("gone@example.test"), store.cleared, "code and attempts must be consumed once")
        }

    @Test
    fun `confirm normalizes case and whitespace before matching`() =
        runBlocking {
            val validCode = "ABCD1234"
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore(storedHash = RecoveryCode.hash(validCode))
            val email = RecordingEmailUseCase()

            // A submit with lower case and spaces must still match after normalization.
            service(query, store, email).confirmRecovery("gone@example.test", "  abcd1234  ")

            assertEquals(listOf("user-gone"), query.restored)
        }

    @Test
    fun `confirm fails uniformly when no code was issued or it expired`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore(storedHash = null) // find -> null
            val email = RecordingEmailUseCase()

            val ex =
                assertFailsWith<DomainException> {
                    service(query, store, email).confirmRecovery("gone@example.test", "ANYCODE1")
                }

            assertEquals(ErrorCode.BAD_REQUEST, ex.errorCode)
            assertTrue(query.restored.isEmpty(), "no restore on expired/missing code")
        }

    @Test
    fun `confirm fails and consumes an attempt on a wrong code`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore(storedHash = RecoveryCode.hash("ABCD1234"))
            val email = RecordingEmailUseCase()

            val ex =
                assertFailsWith<DomainException> {
                    service(query, store, email).confirmRecovery("gone@example.test", "WRONG567")
                }

            assertEquals(ErrorCode.BAD_REQUEST, ex.errorCode)
            assertEquals(1, store.attempts, "a wrong attempt must be counted")
            assertTrue(query.restored.isEmpty(), "wrong code must not restore")
            assertTrue(store.invalidated.isEmpty(), "a single wrong attempt must not invalidate")
        }

    @Test
    fun `confirm invalidates the code and fails once attempts exceed the max`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            // Already at the maximum (5) attempts; the next attempt makes 6, over the limit.
            val store = FakeRecoveryCodeStore(storedHash = RecoveryCode.hash("ABCD1234"))
            store.attempts = 5
            val email = RecordingEmailUseCase()

            val ex =
                assertFailsWith<DomainException> {
                    // Even with the right code, too many attempts must invalidate and then fail.
                    service(query, store, email).confirmRecovery("gone@example.test", "ABCD1234")
                }

            assertEquals(ErrorCode.BAD_REQUEST, ex.errorCode)
            assertEquals(listOf("gone@example.test"), store.invalidated, "code must be invalidated on attempt overflow")
            assertTrue(query.restored.isEmpty(), "no restore after attempt overflow")
        }

    @Test
    fun `all confirm failures use the same BAD_REQUEST message to prevent enumeration`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))

            // Expired (find returns null)
            val expiredEx =
                assertFailsWith<DomainException> {
                    service(query, FakeRecoveryCodeStore(storedHash = null), RecordingEmailUseCase())
                        .confirmRecovery("gone@example.test", "ANYCODE1")
                }
            // Wrong code
            val wrongEx =
                assertFailsWith<DomainException> {
                    service(query, FakeRecoveryCodeStore(storedHash = RecoveryCode.hash("ABCD1234")), RecordingEmailUseCase())
                        .confirmRecovery("gone@example.test", "WRONG567")
                }

            assertEquals(expiredEx.errorCode, wrongEx.errorCode)
            assertEquals(expiredEx.message, wrongEx.message, "failure messages must be indistinguishable")
        }

    @Test
    fun `request and confirm match the stored lower-case email whatever the casing`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore()
            val email = RecordingEmailUseCase()
            val svc = service(query, store, email)

            svc.requestRecovery("  Gone@Example.TEST ")
            val (to, code) = email.sent.single()
            assertEquals("gone@example.test", to)
            svc.confirmRecovery("GONE@example.test", code)

            assertEquals(listOf("user-gone"), query.restored)
        }

    @Test
    fun `no code is mailed once the attempts are used up`() =
        runBlocking {
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store = FakeRecoveryCodeStore()
            val email = RecordingEmailUseCase()
            val svc = service(query, store, email)
            store.attempts = properties.maxAttempts.toLong()

            svc.requestRecovery("gone@example.test")

            assertTrue(store.issued.isEmpty())
            assertTrue(email.sent.isEmpty(), "no mail with a code that could never work")
        }

    @Test
    fun `a restored account answers success even if clearing the code fails`() =
        runBlocking {
            val validCode = "ABCD1234"
            val query = FakeUserQueryPort(mapOf("gone@example.test" to "user-gone"))
            val store =
                object : RecoveryCodeStorePort by FakeRecoveryCodeStore(storedHash = RecoveryCode.hash(validCode)) {
                    override suspend fun clear(email: String): Unit = error("redis down")
                }

            service(query, store, RecordingEmailUseCase()).confirmRecovery("gone@example.test", validCode)

            assertEquals(listOf("user-gone"), query.restored)
        }
}
