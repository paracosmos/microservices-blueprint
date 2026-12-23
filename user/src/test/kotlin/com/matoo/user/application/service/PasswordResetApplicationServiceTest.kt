package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.model.PasswordReset
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.notification.EmailMessage
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.recovery.RecoveryCode
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import com.matoo.user.support.NoopTxExecutor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The same cases as the Rust reset tests (services/user/adapters/src/password_reset_http.rs). */
class PasswordResetApplicationServiceTest {
    private val old = UUID.randomUUID().toString()
    private val new = UUID.randomUUID().toString()

    /** Every port: logs the calls in order, and the ones named in [fail] do not answer. */
    private inner class World :
        RecoveryCodeStorePort,
        SessionPort,
        UserCommandPort,
        UserQueryPort,
        EmailUseCase,
        PasswordEncoder {
        val log = CopyOnWriteArrayList<String>()
        var fail: String? = null

        /** Which call of [fail] fails first; later ones fail too. */
        var failFrom = 1
        var codeHash: String? = null
        var mailed: String? = null
        var attempts = 0L
        var locked = false
        var hash = "hash:$old"
        var stall: CompletableDeferred<Unit>? = null
        var stalled = CompletableDeferred<Unit>()
        var changedMeanwhile = false

        fun call(name: String) {
            log += name
            if (name == fail && log.count { it == name } >= failFrom) error("store down")
        }

        override suspend fun issue(
            email: String,
            codeHash: String,
        ): Boolean {
            call("issue")
            this.codeHash = codeHash
            return true
        }

        override suspend fun find(email: String): String? {
            if (fail == "find") error("store down")
            return codeHash.takeIf { email == KIM }
        }

        override suspend fun incrementAttempts(email: String): Long {
            call("check")
            return ++attempts
        }

        override suspend fun invalidate(email: String) {
            codeHash = null
        }

        override suspend fun consume(
            email: String,
            codeHash: String,
        ): Boolean {
            call("consume")
            return (this.codeHash == codeHash).also { if (it) this.codeHash = null }
        }

        override suspend fun clear(email: String) = error("not used")

        override suspend fun endAll(memberId: IdType) {
            call("end sessions")
            if (changedMeanwhile) hash = "hash:by someone else"
            if (log.count { it == "end sessions" } == 2) {
                stalled.complete(Unit)
                stall?.await()
            }
        }

        override suspend fun holdNewSignInMethods(memberId: IdType) = call("hold")

        override suspend fun resetSignInFailures(email: String) = call("reset failures")

        override suspend fun lock(memberId: IdType): String? {
            call("lock")
            return "token".takeIf { !locked }
        }

        override suspend fun unlock(
            memberId: IdType,
            token: String,
        ) = call("unlock")

        override suspend fun revokeAccess(memberId: IdType) = error("not used")

        override suspend fun reinstateAccess(memberId: IdType) = error("not used")

        override fun findByEmail(email: String): User? =
            when (email) {
                KIM -> member(KIM, hash)
                SOCIAL -> member(SOCIAL, null)
                else -> null
            }

        private fun member(
            email: String,
            password: String?,
        ) = User.retrieve("m-1", email, password, "kim", Instant.EPOCH, emptySet(), locale = SupportedLocale.EN)

        override fun resetPassword(
            userId: IdType,
            oldHash: String,
            newHash: String,
            at: Instant,
        ): PasswordReset? {
            if (fail == "database") error("database down")
            if (hash != oldHash) return null
            hash = newHash
            return PasswordReset(identitiesRemoved = 1)
        }

        override suspend fun sendPasswordResetMail(
            to: String,
            locale: SupportedLocale,
            code: String,
        ) {
            inEnglish(locale)
            call("mail code $to")
            mailed = code
        }

        override suspend fun sendPasswordChangedMail(
            to: String,
            locale: SupportedLocale,
        ) {
            inEnglish(locale)
            call("mail changed")
        }

        /** The language of the member; another one leaves the mail out of [log]. */
        private fun inEnglish(locale: SupportedLocale) = check(locale == SupportedLocale.EN)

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
        ) = error("not used")

        override suspend fun send(message: EmailMessage) = error("not used")

        override suspend fun sendCommentNotificationMail(
            to: String,
            locale: SupportedLocale,
            receiverName: String,
            commenterName: String,
            postUrl: String,
        ) = error("not used")

        override fun encode(rawPassword: CharSequence?): String {
            call("hash")
            return "hash:$rawPassword"
        }

        override fun matches(
            rawPassword: CharSequence?,
            encodedPassword: String?,
        ): Boolean = error("not used")

        override fun findById(id: IdType): User? = null

        override fun findByIdentity(
            provider: ProviderKey,
            providerUid: String,
        ): User? = null

        override fun existsByEmail(email: String): Boolean = false

        override fun existsActiveAdmin(): Boolean = false

        override fun hasAnyUser(): Boolean = true

        override fun findRestorable(
            email: String,
            since: Instant,
        ): Restorable? = null

        override fun save(data: User): User = data

        override fun deleteById(id: IdType): Boolean = false

        override fun grantAdmin(userId: IdType): Int = 0

        override fun updatePassword(
            userId: IdType,
            oldHash: String,
            newHash: String,
            changedAt: Instant?,
        ): Boolean = false

        override fun lockActive(userId: IdType): Boolean = true

        override fun verifyEmail(
            userId: IdType,
            at: Instant,
        ): Boolean = error("not used")

        override fun unlinkIdentity(
            userId: IdType,
            provider: ProviderKey,
        ): Boolean = false

        override fun restoreWithdrawn(
            userId: IdType,
            since: Instant,
        ): Boolean = false

        override fun updateProfile(
            userId: IdType,
            nickname: String?,
            locale: SupportedLocale?,
        ): Boolean = false

        override fun republishAfter(
            after: IdType?,
            limit: Int,
        ): IdType? = null

        override fun purgeWithdrawnBefore(
            cutoff: Instant,
            limit: Int,
        ): Int = 0
    }

    private fun service(
        world: World,
        tasks: CodeMailTasks = CodeMailTasks(CoroutineScope(Dispatchers.Unconfined + SupervisorJob())),
    ) = PasswordResetApplicationService(
        codes = world,
        properties = RecoveryProperties(codeLength = 8, ttlSeconds = 600, maxAttempts = 5),
        userQueryPort = world,
        userCommandPort = world,
        sessionPort = world,
        changes = MemberChangeLock(world),
        emailUseCase = world,
        codeMailTasks = tasks,
        passwordEncoder = world,
        txExecutor = NoopTxExecutor(),
        scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob()),
        // On the caller's thread, so the mail is logged before the call returns.
        hashing = Dispatchers.Unconfined,
    )

    private fun withCode(): World = World().apply { codeHash = RecoveryCode.hash(CODE) }

    private suspend fun PasswordResetApplicationService.refused(
        email: String = KIM,
        code: String = CODE,
    ): DomainException = assertFailsWith { confirmReset(email, code, new) }

    @Test
    fun `a request mails a code only to an active member with a password and never fails`() =
        runBlocking {
            val world = World()
            val reset = service(world)
            reset.requestReset("nobody@example.com")
            reset.requestReset(SOCIAL)
            assertEquals(emptyList(), world.log.toList())

            reset.requestReset("  Kim@Example.com ")
            assertEquals(listOf("issue", "mail code $KIM"), world.log.toList())
            assertEquals(world.codeHash, RecoveryCode.hash(checkNotNull(world.mailed)))

            for (down in listOf("issue", "mail code $KIM")) {
                service(World().apply { fail = down }).requestReset(KIM)
            }
        }

    @Test
    fun `a request over the limit is dropped and a change notice waits for its turn`() =
        runBlocking {
            val world = withCode()
            val tasks = CodeMailTasks(CoroutineScope(Dispatchers.Unconfined + SupervisorJob()))
            val busy = CompletableDeferred<Unit>()
            repeat(CodeMailTasks.MAX_IN_FLIGHT) { tasks.launchOrDrop("test") { busy.await() } }
            val reset = service(world, tasks)

            reset.requestReset(KIM)
            assertEquals(emptyList(), world.log.toList())
            reset.confirmReset(KIM, CODE, new)
            assertEquals("reset failures", world.log.last())

            busy.complete(Unit)
            assertEquals("mail changed", world.log.last())
            reset.requestReset(KIM)
            assertEquals("mail code $KIM", world.log.last(), "room again")
        }

    @Test
    fun `a right code stores the password and ends the sessions once`() =
        runBlocking {
            val world = withCode()
            val reset = service(world)
            reset.confirmReset(" Kim@example.com", " ${CODE.lowercase()} ", new)
            assertEquals(
                listOf(
                    "check",
                    "lock",
                    "hold",
                    "hash",
                    "end sessions",
                    "consume",
                    "end sessions",
                    "unlock",
                    "reset failures",
                    "mail changed",
                ),
                world.log.toList(),
            )
            assertEquals("hash:$new", world.hash)
            assertEquals(ErrorCode.BAD_REQUEST, reset.refused().errorCode, "the code is spent")
        }

    @Test
    fun `every wrong email or code fails the same`() =
        runBlocking {
            val world = withCode()
            val reset = service(world)
            val wrong = reset.refused(code = "WRONG567")
            assertEquals(ErrorCode.BAD_REQUEST, wrong.errorCode)
            assertEquals(wrong.message, reset.refused(email = "nobody@example.com").message)
            assertEquals(wrong.message, service(World()).refused().message, "no code issued")

            world.attempts = 5
            assertEquals(wrong.message, reset.refused().message, "attempts used up")
            assertEquals(null, world.codeHash)
            assertEquals("hash:$old", world.hash)
        }

    @Test
    fun `a store that does not answer is 503 and changes nothing`() =
        runBlocking {
            for (down in listOf("find", "check", "lock", "hold", "end sessions", "consume")) {
                val world = withCode().apply { fail = down }
                assertEquals(ErrorCode.SERVICE_UNAVAILABLE, service(world).refused().errorCode, down)
                assertEquals("hash:$old", world.hash, down)
                assertEquals(RecoveryCode.hash(CODE), world.codeHash, "$down: code kept")
            }
        }

    @Test
    fun `steps after the change do not fail it`() =
        runBlocking {
            for (down in listOf("end sessions", "unlock", "reset failures", "mail changed")) {
                val world =
                    withCode().apply {
                        fail = down
                        failFrom = if (down == "end sessions") 2 else 1
                    }
                service(world).confirmReset(KIM, CODE, new)
                assertEquals("hash:$new", world.hash, down)
                assertEquals("mail changed", world.log.last(), down)
            }
        }

    @Test
    fun `a request dropped after the change still gets its last steps`() =
        runBlocking {
            val world = withCode().apply { stall = CompletableDeferred() }
            val request = launch(Dispatchers.Default) { service(world).confirmReset(KIM, CODE, new) }
            world.stalled.await()
            request.cancelAndJoin()
            assertEquals("end sessions", world.log.last())

            world.stall?.complete(Unit)
            assertEquals(listOf("unlock", "reset failures", "mail changed"), world.log.takeLast(3))
            assertEquals("hash:$new", world.hash)
        }

    @Test
    fun `another change to the account is a conflict`() =
        runBlocking {
            val held = withCode().apply { locked = true }
            assertEquals(ErrorCode.CONFLICT, service(held).refused().errorCode)
            assertEquals(listOf("check", "lock"), held.log.toList())

            val changed = withCode().apply { changedMeanwhile = true }
            assertEquals(ErrorCode.CONFLICT, service(changed).refused().errorCode)
            assertEquals("hash:by someone else", changed.hash)
            assertEquals("unlock", changed.log.last())
        }

    @Test
    fun `a database failure after the code is spent is passed on`() =
        runBlocking {
            val world = withCode().apply { fail = "database" }
            assertFailsWith<IllegalStateException> { service(world).confirmReset(KIM, CODE, new) }
            assertEquals("hash:$old", world.hash)
            assertTrue("unlock" in world.log)
            assertEquals(ErrorCode.BAD_REQUEST, service(world).refused().errorCode, "the code is spent")
        }

    private companion object {
        const val KIM = "kim@example.com"
        const val SOCIAL = "social@example.com"
        const val CODE = "ABCD1234"
    }
}
