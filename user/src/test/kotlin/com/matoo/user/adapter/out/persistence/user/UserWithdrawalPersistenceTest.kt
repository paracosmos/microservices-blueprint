package com.matoo.user.adapter.out.persistence.user

import com.matoo.core.event.EventSerde
import com.matoo.core.testsupport.FakeOutboxPort
import com.matoo.user.adapter.out.persistence.notification.NotificationJpaRepository
import com.matoo.user.contracts.MemberChangedEvent
import com.matoo.user.contracts.MemberStatus
import com.matoo.user.domain.model.provider.ProviderKey
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.ActiveProfiles
import tools.jackson.databind.ObjectMapper
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Restore within the retention and the purge after it, on H2 through the native queries. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class UserWithdrawalPersistenceTest {
    // The JPA slice has no Jackson auto-configuration; GlobalExceptionHandler needs an ObjectMapper.
    @TestConfiguration
    class ObjectMapperTestConfig {
        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    @Autowired
    lateinit var userRepository: UserJpaRepository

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

    private val outbox = FakeOutboxPort()

    // Child rows of every kind the purge removes.
    private fun children(userId: String) {
        val native = em.entityManager
        native
            .createNativeQuery(
                "insert into user_identities (id, user_id, provider, provider_uid, created_at) values (?2, ?1, 'google', ?2, ?3)",
            ).setParameter(1, userId)
            .setParameter(2, "p-$userId")
            .setParameter(3, now)
            .executeUpdate()
        native
            .createNativeQuery(
                "insert into push_subscriptions (id, user_id, endpoint, p256dh, auth, active, created_at, updated_at) " +
                    "values (?1, ?1, ?2, 'k', 'a', true, ?3, ?3)",
            ).setParameter(1, userId)
            .setParameter(2, "https://push.example/$userId")
            .setParameter(3, now)
            .executeUpdate()
        native
            .createNativeQuery("insert into notifications (id, user_id, kind, payload, created_at) values (?1, ?1, 'k', '{}', ?2)")
            .setParameter(1, userId)
            .setParameter(2, now)
            .executeUpdate()
        native
            .createNativeQuery("insert into mfa_recovery_codes (user_id, code_hash, created_at) values (?1, ?2, ?3)")
            .setParameter(1, userId)
            .setParameter(2, "h-$userId")
            .setParameter(3, now)
            .executeUpdate()
    }

    private fun count(
        table: String,
        userId: String,
    ): Long =
        (
            em.entityManager
                .createNativeQuery("select count(*) from $table where user_id = ?1")
                .setParameter(1, userId)
                .singleResult as Number
        ).toLong()

    private val adapter by lazy {
        UserPersistenceAdapter(
            userRepository,
            UserMapper(),
            MemberEventRecorder(memberEvents, outbox),
            memberEvents,
            identities,
            recoveryCodes,
            notifications,
        )
    }
    private val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
    private val cutoff = now.minus(Duration.ofDays(30))

    private fun member(
        userId: String,
        withdrawnAt: Instant? = null,
    ) {
        userRepository.save(
            UserEntity(userId = userId, email = "$userId@example.com", name = "m-$userId", password = "enc:pw", createdAt = now),
        )
        if (withdrawnAt != null) userRepository.softDeleteById(userId, withdrawnAt)
    }

    @Test
    fun `withdrawing tells whether an active member was withdrawn`() {
        member("active")
        member("gone", withdrawnAt = now)

        assertTrue(adapter.deleteById("active"))
        assertFalse(adapter.deleteById("active"), "already withdrawn")
        assertFalse(adapter.deleteById("gone"))
        assertFalse(adapter.deleteById("nobody"))
    }

    @Test
    fun `restore revives only the caller's row withdrawn within the retention`() {
        member("recent", withdrawnAt = now.minus(Duration.ofDays(1)))
        member("other", withdrawnAt = now.minus(Duration.ofDays(1)))
        member("expired", withdrawnAt = now.minus(Duration.ofDays(31)))
        member("active")

        assertTrue(adapter.restoreWithdrawn("recent", cutoff))
        assertNotNull(userRepository.findByUserId("recent"))
        assertNull(userRepository.findByUserId("other"), "another member stays withdrawn")
        assertFalse(adapter.restoreWithdrawn("expired", cutoff), "past the retention")
        assertFalse(adapter.restoreWithdrawn("active", cutoff))
        assertFalse(adapter.restoreWithdrawn("no-such-user", cutoff))
    }

    @Test
    fun `the purge deletes members withdrawn before the cutoff in batches and is idempotent`() {
        member("old-1", withdrawnAt = now.minus(Duration.ofDays(40)))
        member("old-2", withdrawnAt = now.minus(Duration.ofDays(31)))
        member("recent", withdrawnAt = now.minus(Duration.ofDays(1)))
        member("active")
        children("old-1")
        children("recent")

        assertEquals(1, adapter.purgeWithdrawnBefore(cutoff, 1), "the oldest first, up to the limit")
        assertEquals(0, count("user_identities", "old-1"))
        assertEquals(0, count("push_subscriptions", "old-1"))
        assertEquals(0, count("mfa_recovery_codes", "old-1"))
        assertEquals(0, count("notifications", "old-1"))
        assertEquals(1, count("user_identities", "recent"))
        assertEquals(1, count("notifications", "recent"))
        assertEquals(1, adapter.purgeWithdrawnBefore(cutoff, 500))
        assertEquals(0, adapter.purgeWithdrawnBefore(cutoff, 500))
        assertEquals(2, userRepository.countIncludingDeleted())
        assertNotNull(userRepository.findByUserId("active"))
        assertTrue(adapter.restoreWithdrawn("recent", cutoff), "a member within the retention is kept")
    }

    @Test
    fun `a provider account finds its active member and reads back the provider`() {
        member("linked")
        children("linked")
        member("gone", withdrawnAt = now)
        children("gone")
        em.flush()
        em.clear()

        val found = adapter.findByIdentity(ProviderKey.GOOGLE, "p-linked")

        assertEquals("linked", found?.userId)
        assertEquals(listOf(ProviderKey.GOOGLE), found?.providers()?.map { it.providerKey })
        assertNull(adapter.findByIdentity(ProviderKey.GITHUB, "p-linked"), "another provider")
        assertNull(adapter.findByIdentity(ProviderKey.GOOGLE, "p-gone"), "a withdrawn member")
    }

    private fun snapshots(userId: String): List<MemberChangedEvent> =
        outbox.events
            .map { EventSerde.deserializeEnvelope(it.body, MemberChangedEvent::class.java) }
            .onEach { assertEquals("user", it.source) }
            .map { it.payload }
            .filter { it.userId == userId }

    @Test
    fun `every member change records a newer snapshot`() {
        member("m")

        assertTrue(adapter.updateProfile("m", "lee", null))
        assertTrue(adapter.deleteById("m"))
        assertFalse(adapter.updateProfile("m", "park", null), "a withdrawn member keeps its name")
        assertTrue(adapter.restoreWithdrawn("m", cutoff))
        assertEquals(
            listOf(
                MemberChangedEvent("m", "lee", null, MemberStatus.ACTIVE, 1),
                MemberChangedEvent("m", "lee", null, MemberStatus.WITHDRAWN, 2),
                MemberChangedEvent("m", "lee", null, MemberStatus.ACTIVE, 3),
            ),
            snapshots("m"),
        )
    }

    @Test
    fun `failed changes record nothing and the purge records the last snapshot`() {
        member("old", withdrawnAt = now.minus(Duration.ofDays(40)))

        assertFalse(adapter.deleteById("nobody"))
        assertFalse(adapter.updateProfile("nobody", "x", null))
        assertTrue(outbox.events.isEmpty())
        assertEquals(1, adapter.purgeWithdrawnBefore(cutoff, 10))
        assertEquals(listOf(MemberChangedEvent("old", null, null, MemberStatus.DELETED, 1)), snapshots("old"))
    }

    @Test
    fun `republishing walks every member once, withdrawn ones too`() {
        member("a")
        member("b", withdrawnAt = now)
        member("c")

        assertEquals("b", adapter.republishAfter(null, 2))
        assertEquals("c", adapter.republishAfter("b", 2))
        assertNull(adapter.republishAfter("c", 2))
        val ids = outbox.events.map { EventSerde.deserializeEnvelope(it.body, MemberChangedEvent::class.java).payload.userId }
        assertEquals(listOf("a", "b", "c"), ids)
        assertEquals(MemberStatus.WITHDRAWN, snapshots("b").single().status)
    }
}
