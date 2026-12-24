package com.matoo.user.application.service

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.TooManyRequestsException
import com.matoo.core.testsupport.FakeOutboxPort
import com.matoo.user.adapter.out.persistence.notification.NotificationJpaRepository
import com.matoo.user.adapter.out.persistence.user.LocalPasswordPersistenceAdapter
import com.matoo.user.adapter.out.persistence.user.MemberEventJpaRepository
import com.matoo.user.adapter.out.persistence.user.MemberEventRecorder
import com.matoo.user.adapter.out.persistence.user.MfaRecoveryCodeJpaRepository
import com.matoo.user.adapter.out.persistence.user.UserEntity
import com.matoo.user.adapter.out.persistence.user.UserIdentityJpaRepository
import com.matoo.user.adapter.out.persistence.user.UserJpaRepository
import com.matoo.user.adapter.out.persistence.user.UserMapper
import com.matoo.user.adapter.out.persistence.user.UserPersistenceAdapter
import com.matoo.user.application.port.`in`.EmailUseCase
import com.matoo.user.application.port.out.RecoveryCodeStorePort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.notification.EmailMessage
import com.matoo.user.domain.model.recovery.RecoveryCode
import com.matoo.user.infrastructure.config.recovery.RecoveryProperties
import com.matoo.user.support.NoopTxExecutor
import com.matoo.user.support.RecordingSessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The same cases as the Rust local link tests, on H2 through the real persistence adapter. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class LocalLinkApplicationServiceTest {
    @TestConfiguration
    class ObjectMapperTestConfig {
        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    @Autowired
    lateinit var users: UserJpaRepository

    @Autowired
    lateinit var em: TestEntityManager

    @Autowired
    lateinit var identities: UserIdentityJpaRepository

    @Autowired
    lateinit var memberEvents: MemberEventJpaRepository

    @Autowired
    lateinit var recoveryCodes: MfaRecoveryCodeJpaRepository

    @Autowired
    lateinit var notifications: NotificationJpaRepository

    /** One code per email; [cooldown] refuses a new one. */
    private class Codes : RecoveryCodeStorePort {
        val hashes = mutableMapOf<String, String>()
        val attempts = mutableMapOf<String, Long>()
        var cooldown = false

        override suspend fun issue(
            email: String,
            codeHash: String,
        ): Boolean {
            if (cooldown) return false
            hashes[email] = codeHash
            cooldown = true
            return true
        }

        override suspend fun find(email: String): String? = hashes[email]

        override suspend fun incrementAttempts(email: String): Long = attempts.merge(email, 1, Long::plus)!!

        override suspend fun invalidate(email: String) {
            hashes.remove(email)
        }

        override suspend fun consume(
            email: String,
            codeHash: String,
        ): Boolean = (hashes[email] == codeHash).also { if (it) clear(email) }

        override suspend fun clear(email: String) {
            hashes.remove(email)
            attempts.remove(email)
        }
    }

    /** Mail as (to, what); [down] fails every send. */
    private class Mail : EmailUseCase {
        val sent = mutableListOf<Pair<String, String>>()
        var down = false

        override suspend fun sendLocalLinkCodeMail(
            to: String,
            locale: SupportedLocale,
            code: String,
        ) {
            check(!down) { "mail down" }
            sent += to to "${locale.tag} code $code"
        }

        override suspend fun sendLocalLinkedMail(
            to: String,
            locale: SupportedLocale,
        ) {
            sent += to to "${locale.tag} linked"
        }

        override suspend fun send(message: EmailMessage) = error("not used")

        override suspend fun sendCommentNotificationMail(
            to: String,
            locale: SupportedLocale,
            receiverName: String,
            commenterName: String,
            postUrl: String,
        ) = error("not used")

        override suspend fun sendAccountRecoveryMail(
            to: String,
            locale: SupportedLocale,
            code: String,
        ) = error("not used")

        override suspend fun sendPasswordResetMail(
            to: String,
            locale: SupportedLocale,
            code: String,
        ) = error("not used")

        override suspend fun sendPasswordChangedMail(
            to: String,
            locale: SupportedLocale,
        ) = error("not used")

        override suspend fun sendEmailVerificationMail(
            to: String,
            locale: SupportedLocale,
            link: String,
        ) = error("not used")
    }

    private val encoder =
        object : PasswordEncoder {
            override fun encode(rawPassword: CharSequence?): String = "hash:$rawPassword"

            override fun matches(
                rawPassword: CharSequence?,
                encodedPassword: String?,
            ): Boolean = encodedPassword == "hash:$rawPassword"
        }

    private val codes = Codes()
    private val mail = Mail()
    private val properties = RecoveryProperties()
    private val now = Instant.parse("2026-12-18T12:00:00Z")

    private val service by lazy {
        val adapter =
            UserPersistenceAdapter(
                users,
                UserMapper(),
                MemberEventRecorder(memberEvents, FakeOutboxPort()),
                memberEvents,
                identities,
                recoveryCodes,
                notifications,
            )
        LocalLinkApplicationService(
            codes,
            properties,
            adapter,
            adapter,
            LocalPasswordPersistenceAdapter(identities),
            MemberChangeLock(RecordingSessions()),
            mail,
            CodeMailTasks(CoroutineScope(Dispatchers.Unconfined)),
            encoder,
            NoopTxExecutor(),
            Dispatchers.Unconfined,
            Clock.fixed(now, ZoneOffset.UTC),
        )
    }

    private fun member(
        id: String,
        password: String? = null,
        provider: String? = "google",
    ) {
        users.save(UserEntity(userId = id, email = "$id@example.com", name = id, password = password, createdAt = now, locale = "en"))
        users.flush()
        provider?.let {
            sql("insert into user_identities (id, user_id, provider, provider_uid, created_at) values ('$id-$it', '$id', '$it', '$id', ?1)")
        }
        em.clear()
    }

    private fun sql(statement: String) =
        em.entityManager
            .createNativeQuery(statement)
            .setParameter(1, now)
            .executeUpdate()

    private fun sql0(statement: String) = em.entityManager.createNativeQuery(statement).executeUpdate()

    private fun providers(id: String): List<Any?> =
        em.entityManager.createNativeQuery("select provider from user_identities where user_id = '$id' order by provider").resultList

    private fun mailedCode(): String =
        mail.sent
            .last()
            .second
            .removePrefix("en code ")

    private suspend fun failsWith(
        code: ErrorCode,
        block: suspend () -> Unit,
    ) = assertEquals(code, assertFailsWith<DomainException> { block() }.errorCode)

    @Test
    fun `a member who signed up with a provider links a password once, with the local identity and a verified email`() =
        runBlocking {
            member("lee")
            service.sendCode("lee")
            assertEquals("lee@example.com", mail.sent.single().first)
            assertEquals(60, assertFailsWith<TooManyRequestsException> { service.sendCode("lee") }.retryAfterSecs)

            failsWith(ErrorCode.BAD_REQUEST) { service.checkCode("lee", "WRONG123") }
            val code = mailedCode()
            service.checkCode("lee", " ${code.lowercase()} ")
            service.link("lee", code, service.hash("a-long-enough-password"))

            em.clear()
            val lee = assertNotNull(users.findByUserId("lee"))
            assertEquals("hash:a-long-enough-password", lee.password)
            assertEquals(now, lee.passwordChangedAt)
            assertEquals(now, lee.emailVerifiedAt)
            assertEquals(listOf<Any?>("google", "local"), providers("lee"))
            assertEquals("lee@example.com" to "en linked", mail.sent.last())

            failsWith(ErrorCode.CONFLICT) { service.sendCode("lee") }
            failsWith(ErrorCode.CONFLICT) { service.link("lee", code, "hash:again") }
        }

    @Test
    fun `the code is spent before the write, and a used code links nothing`() =
        runBlocking {
            member("park")
            failsWith(ErrorCode.BAD_REQUEST) { service.link("park", "ABCD2345", "hash") }
            service.sendCode("park")
            val code = mailedCode()
            repeat(properties.maxAttempts) { failsWith(ErrorCode.BAD_REQUEST) { service.checkCode("park", "WRONG123") } }
            failsWith(ErrorCode.BAD_REQUEST) { service.checkCode("park", code) }
            assertNull(codes.hashes["park@example.com"], "too many attempts drop the code")
            em.clear()
            assertNull(users.findByUserId("park")?.password)
        }

    @Test
    fun `an unsent code is dropped so the member can ask again`() =
        runBlocking {
            member("choi")
            mail.down = true
            failsWith(ErrorCode.SERVICE_UNAVAILABLE) { service.sendCode("choi") }
            assertTrue(codes.hashes.isEmpty())
        }

    @Test
    fun `a password, a suspension or a withdrawal refuses the link`() =
        runBlocking {
            member("kim", password = "hash:old", provider = "local")
            failsWith(ErrorCode.CONFLICT) { service.sendCode("kim") }
            member("banned")
            sql0("update users set suspended_at = created_at where id = 'banned'")
            em.clear()
            failsWith(ErrorCode.UNAUTHORIZED) { service.sendCode("banned") }
            member("gone")
            sql0("update users set deleted_at = created_at where id = 'gone'")
            em.clear()
            failsWith(ErrorCode.UNAUTHORIZED) { service.sendCode("gone") }
            assertTrue(mail.sent.isEmpty())

            // A suspension between the code and the write.
            member("late")
            service.sendCode("late")
            val code = mailedCode()
            sql0("update users set suspended_at = created_at where id = 'late'")
            em.clear()
            failsWith(ErrorCode.UNAUTHORIZED) { service.link("late", code, "hash") }
            assertEquals(listOf<Any?>("google"), providers("late"))
        }

    @Test
    fun `a local row left without a password is reused`() =
        runBlocking {
            member("odd", provider = "local")
            service.sendCode("odd")
            service.link("odd", mailedCode(), "hash:new")
            em.clear()
            assertEquals("hash:new", users.findByUserId("odd")?.password)
            assertEquals(listOf<Any?>("local"), providers("odd"))
        }
}
