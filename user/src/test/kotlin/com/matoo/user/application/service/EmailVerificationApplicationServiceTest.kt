package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.TooManyRequestsException
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.out.SessionPort
import com.matoo.user.application.port.out.TokenIssue
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.application.port.out.VerificationTokenPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.user.User
import com.matoo.user.infrastructure.config.notification.NotificationProperties
import com.matoo.user.support.NoopTxExecutor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The same cases as the Rust tests (services/user/adapters/src/email_verification_http.rs). */
class EmailVerificationApplicationServiceTest {
    /** Members, tokens and mails. A member gets one token until [asked] is cleared; the call named in [fail] does not answer. */
    private class World : VerificationTokenPort {
        val members = mutableMapOf<IdType, User>()
        val tokens = mutableMapOf<String, IdType>()
        val asked = mutableListOf<IdType>()
        val mails = mutableListOf<Pair<String, String>>()
        var fail: String? = null
        var stall: CompletableDeferred<Unit>? = null

        fun call(name: String) {
            if (name == fail) error("store down")
        }

        fun member(
            id: IdType,
            verified: Boolean = false,
        ): IdType {
            val user = User.retrieve(id, "$id@example.com", "hash", id, Instant.EPOCH, emptySet(), locale = SupportedLocale.EN)
            if (verified) user.verifyEmail()
            members[id] = user
            return id
        }

        fun verified(id: IdType): Boolean = members.getValue(id).isEmailVerified()

        override suspend fun issue(userId: IdType): TokenIssue {
            call("issue")
            if (userId in asked) return TokenIssue.Wait(42)
            asked += userId
            val token = "t${tokens.size + 1}"
            tokens[token] = userId
            return TokenIssue.Issued(token)
        }

        override suspend fun owner(token: String): IdType? {
            call("owner")
            return tokens[token]
        }

        override suspend fun drop(token: String) {
            call("drop")
            tokens.remove(token)
        }

        suspend fun mail(
            to: String,
            link: String,
        ) {
            call("mail")
            stall?.await()
            mails += to to link
        }
    }

    /** A port whose calls all fail the test; the fakes below override the ones in use. */
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("unexpected call: ${method.name}")
        } as T

    private val world = World()
    private val service =
        EmailVerificationApplicationService(
            tokens = world,
            userQueryPort =
                object : UserQueryPort by unused<UserQueryPort>() {
                    override fun findById(id: IdType): User? = world.members[id]
                },
            userCommandPort =
                object : UserCommandPort by unused<UserCommandPort>() {
                    override fun verifyEmail(
                        userId: IdType,
                        at: Instant,
                    ): Boolean {
                        world.call("database")
                        return world.members[userId]?.verifyEmail() != null
                    }
                },
            emailUseCase =
                object : EmailUseCase by unused<EmailUseCase>() {
                    override suspend fun sendEmailVerificationMail(
                        to: String,
                        locale: SupportedLocale,
                        link: String,
                    ) {
                        check(locale == SupportedLocale.EN) { "not the language of the member" }
                        world.mail(to, link)
                    }
                },
            changes = MemberChangeLock(unused<SessionPort>()),
            txExecutor = NoopTxExecutor(),
            notificationProperties = NotificationProperties("https://web.example/"),
            // Background work runs on the caller's thread until it suspends.
            scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob()),
        )

    private suspend fun refused(call: suspend () -> Unit): Pair<ErrorCode, String?> {
        val e = assertFailsWith<DomainException> { call() }
        return e.errorCode to e.message
    }

    private val invalid = ErrorCode.BAD_REQUEST to "invalid email verification"

    @Test
    fun `a password sign-up mails one link that its member confirms`() =
        runBlocking {
            val kim = world.member("kim")
            service.signedUp(kim)
            assertEquals(listOf("kim@example.com" to "https://web.example/verify-email#token=t1"), world.mails)
            assertEquals(42, assertFailsWith<TooManyRequestsException> { service.resend(kim) }.retryAfterSecs)

            service.confirm(kim, "t1")
            assertTrue(world.verified(kim))
            assertTrue(world.tokens.isEmpty(), "spent")
            service.confirm(kim, "any")
        }

    @Test
    fun `a resend refuses the account before it counts`() =
        runBlocking {
            val verified = world.member("lee", verified = true)
            assertEquals(ErrorCode.CONFLICT to "the email is already verified", refused { service.resend(verified) })
            assertEquals(ErrorCode.NOT_FOUND, refused { service.resend("withdrawn") }.first)
            assertTrue(world.asked.isEmpty())
        }

    @Test
    fun `a sign-up succeeds whatever happens to its mail`() =
        runBlocking {
            for (down in listOf("issue", "mail")) {
                world.fail = down
                service.signedUp(world.member("by-$down"))
            }
            world.fail = null
            service.signedUp("by-mail")
            assertTrue(world.mails.isEmpty())

            // Every permit came back: as many sends as the limit still fit.
            world.stall = CompletableDeferred()
            repeat(EmailVerificationApplicationService.MAX_IN_FLIGHT) { service.signedUp(world.member("m$it")) }
            assertEquals(EmailVerificationApplicationService.MAX_IN_FLIGHT, world.asked.count { it.startsWith("m") })

            val late = world.member("late")
            service.signedUp(late)
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, refused { service.resend(late) }.first)
            assertTrue(late !in world.asked, "neither one counted")

            checkNotNull(world.stall).complete(Unit)
            service.resend(late)
            assertEquals("late@example.com", world.mails.last().first)
        }

    @Test
    fun `refused resends give their place back`() =
        runBlocking {
            val kim = world.member("kim")
            world.fail = "issue"
            repeat(EmailVerificationApplicationService.MAX_IN_FLIGHT + 1) {
                assertEquals(
                    ErrorCode.SERVICE_UNAVAILABLE to "the mail limits could not be checked, try again",
                    refused { service.resend(kim) },
                )
            }
            world.fail = null
            service.resend(kim)
            assertEquals(1, world.mails.size)
        }

    @Test
    fun `every unusable token fails the same way and verifies no one`() =
        runBlocking {
            val kim = world.member("kim")
            val eve = world.member("eve")
            service.signedUp(kim)
            service.signedUp(eve)
            assertEquals(invalid, refused { service.confirm(kim, "nope") })
            assertEquals(invalid, refused { service.confirm(kim, "t2") })
            assertEquals(invalid, refused { service.confirm(eve, "t1") })
            assertTrue(!world.verified(kim) && !world.verified(eve))
            world.members.remove(eve)
            assertEquals(invalid, refused { service.confirm(eve, "t2") }, "withdrawn")
            service.confirm(kim, "t1")
        }

    @Test
    fun `a failed confirm can be repeated with the same link`() =
        runBlocking {
            val kim = world.member("kim")
            service.signedUp(kim)
            world.fail = "owner"
            assertEquals(ErrorCode.SERVICE_UNAVAILABLE, refused { service.confirm(kim, "t1") }.first)
            world.fail = "database"
            assertFailsWith<IllegalStateException> { service.confirm(kim, "t1") }
            world.fail = "drop"
            service.confirm(kim, "t1")
            assertTrue(world.verified(kim), "dropping may fail")
        }
}
