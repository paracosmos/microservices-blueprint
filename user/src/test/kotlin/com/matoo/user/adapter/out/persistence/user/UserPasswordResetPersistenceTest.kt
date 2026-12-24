package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.testsupport.FakeOutboxPort
import com.matoo.user.adapter.out.persistence.notification.NotificationJpaRepository
import com.matoo.user.application.model.PasswordReset
import com.matoo.user.application.model.TotpSecret
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.ObjectMapper
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a password reset changes on the account, on H2 through the native queries. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class UserPasswordResetPersistenceTest {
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
    lateinit var totpRepository: UserTotpJpaRepository

    @Autowired
    lateinit var recoveryCodes: MfaRecoveryCodeJpaRepository

    @Autowired
    lateinit var notifications: NotificationJpaRepository

    @Autowired
    lateinit var transactions: PlatformTransactionManager

    private val adapter by lazy {
        UserPersistenceAdapter(
            users,
            UserMapper(),
            MemberEventRecorder(memberEvents, FakeOutboxPort()),
            memberEvents,
            identities,
            recoveryCodes,
            notifications,
        )
    }
    private val totp by lazy { UserTotpPersistenceAdapter(users, totpRepository, recoveryCodes) }
    private val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)

    private fun member(verifiedAt: Instant? = null) {
        users.save(
            UserEntity(
                userId = "kim",
                email = "kim@example.com",
                name = "kim",
                password = "old",
                createdAt = now,
                emailVerifiedAt = verifiedAt,
            ),
        )
        users.flush()
        listOf("local", "google", "github").forEach { provider ->
            em.entityManager
                .createNativeQuery(
                    "insert into user_identities (id, user_id, provider, provider_uid, created_at) values (?1, 'kim', ?1, ?1, ?2)",
                ).setParameter(1, provider)
                .setParameter(2, now)
                .executeUpdate()
        }
    }

    private fun providers(): List<Any?> =
        em.entityManager.createNativeQuery("select provider from user_identities where user_id = 'kim' order by provider").resultList

    @Test
    fun `an unverified account loses its providers, is verified and keeps TOTP`() {
        member()
        val secret = TotpSecret("A".repeat(64), 1)
        totp.enable("kim", secret, 1)
        totp.replaceRecoveryCodes("kim", listOf("f".repeat(64)))

        assertNull(adapter.resetPassword("kim", "another", "new", now), "the hash changed meanwhile")
        assertEquals(listOf<Any?>("github", "google", "local"), providers(), "nothing removed")
        assertNull(users.findByUserId("kim")?.emailVerifiedAt)

        assertEquals(PasswordReset(identitiesRemoved = 2), adapter.resetPassword("kim", "old", "new", now))
        val kim = assertNotNull(users.findByUserId("kim"))
        assertEquals("new", kim.password)
        assertEquals(now, kim.passwordChangedAt)
        assertEquals(now, kim.emailVerifiedAt)
        assertEquals(listOf<Any?>("local"), providers())
        assertEquals(secret, totp.find("kim")?.secret)
        assertEquals(1, totp.find("kim")?.recoveryCodesLeft)
    }

    @Test
    fun `a verified account keeps its providers and the time it was verified`() {
        val verifiedAt = now.minus(3, ChronoUnit.DAYS)
        member(verifiedAt)
        assertEquals(PasswordReset(identitiesRemoved = 0), adapter.resetPassword("kim", "old", "new", now))
        assertEquals(verifiedAt, users.findByUserId("kim")?.emailVerifiedAt)
        assertEquals(3, providers().size)
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun `a reset waits for a provider being linked and counts what it verified`() {
        val tx = TransactionTemplate(transactions)
        tx.executeWithoutResult { member() }
        try {
            lateinit var reset: CompletableFuture<PasswordReset?>
            tx.executeWithoutResult {
                adapter.lockActive("kim")
                // A provider with the same email verifies it.
                sql("update users set email_verified_at = created_at where id = 'kim'")
                reset = CompletableFuture.supplyAsync { tx.execute { adapter.resetPassword("kim", "old", "new", now) } }
                assertFailsWith<TimeoutException> { reset.get(300, TimeUnit.MILLISECONDS) }
            }
            assertEquals(PasswordReset(identitiesRemoved = 0), reset.get(10, TimeUnit.SECONDS))
        } finally {
            tx.executeWithoutResult {
                sql("delete from user_identities where user_id = 'kim'")
                sql("delete from users where id = 'kim'")
            }
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun `saving a member read before the email was verified keeps the verification`() {
        val tx = TransactionTemplate(transactions)
        tx.executeWithoutResult { member() }
        try {
            tx.executeWithoutResult {
                val stale = assertNotNull(adapter.findById("kim"))
                CompletableFuture.supplyAsync { tx.execute { adapter.verifyEmail("kim", now) } }.get(10, TimeUnit.SECONDS)
                adapter.save(stale)
            }
            assertEquals(now, tx.execute { users.findByUserId("kim")?.emailVerifiedAt })
        } finally {
            tx.executeWithoutResult {
                sql("delete from user_identities where user_id = 'kim'")
                sql("delete from users where id = 'kim'")
            }
        }
    }

    private fun sql(statement: String) = em.entityManager.createNativeQuery(statement).executeUpdate()

    @Test
    fun `verifying an email stamps it once and only for an active member`() {
        member()
        assertTrue(adapter.verifyEmail("kim", now))
        assertEquals(now, users.findByUserId("kim")?.emailVerifiedAt)
        assertTrue(adapter.verifyEmail("kim", now.plusSeconds(3600)), "a repeat")
        assertEquals(now, users.findByUserId("kim")?.emailVerifiedAt, "the first time stays")
        assertEquals(3, providers().size)

        adapter.deleteById("kim")
        assertFalse(adapter.verifyEmail("kim", now))
        assertFalse(adapter.verifyEmail("nobody", now))
    }

    @Test
    fun `a withdrawn or unknown member has nothing to reset`() {
        member()
        adapter.deleteById("kim")
        assertNull(adapter.resetPassword("kim", "old", "new", now))
        assertNull(adapter.resetPassword("nobody", "old", "new", now))
    }
}
