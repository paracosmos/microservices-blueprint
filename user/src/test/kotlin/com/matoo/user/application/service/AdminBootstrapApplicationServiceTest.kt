package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.transaction.TxExecutor
import com.matoo.user.application.model.PasswordReset
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.port.`in`.AdminCreation
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.user.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdminBootstrapApplicationServiceTest {
    private class InTx : TxExecutor {
        var open = false

        override suspend fun <T> tx(block: () -> T): T {
            open = true
            try {
                return block()
            } finally {
                open = false
            }
        }

        override suspend fun <T> readTx(block: () -> T): T = block()
    }

    /** Active members by email, admins among them, and withdrawn emails. */
    private class Users(
        private val tx: InTx,
        val active: MutableMap<String, Boolean> = mutableMapOf(),
        val withdrawn: MutableSet<String> = mutableSetOf(),
        private val failSave: Boolean = false,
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

        private val ids = mutableMapOf<IdType, String>()

        override fun findById(id: IdType): User? = null

        override fun findByIdentity(
            provider: com.matoo.user.domain.model.provider.ProviderKey,
            providerUid: String,
        ): User? = null

        override fun findByEmail(email: String): User? = null

        override fun existsByEmail(email: String) = email in active || email in withdrawn

        override fun existsActiveAdmin() = active.containsValue(true)

        override fun hasAnyUser() = active.isNotEmpty() || withdrawn.isNotEmpty()

        override fun findRestorable(
            email: String,
            since: java.time.Instant,
        ): Restorable? = null

        override fun save(data: User): User {
            check(tx.open) { "save outside the transaction" }
            if (failSave) {
                withdrawn.add(data.email)
                throw DataIntegrityViolationException("duplicate email")
            }
            active[data.email] = false
            ids[data.userId] = data.email
            return data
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

        override fun updatePassword(
            userId: IdType,
            oldHash: String,
            newHash: String,
            changedAt: Instant?,
        ) = false

        override fun resetPassword(
            userId: IdType,
            oldHash: String,
            newHash: String,
            at: Instant,
        ): PasswordReset? = null

        override fun grantAdmin(userId: IdType): Int {
            check(tx.open) { "grant outside the transaction" }
            val email = ids[userId] ?: return 0
            active[email] = true
            return 1
        }
    }

    private object PlainEncoder : PasswordEncoder {
        override fun encode(rawPassword: CharSequence?) = "enc:$rawPassword"

        override fun matches(
            rawPassword: CharSequence?,
            encodedPassword: String?,
        ) = encodedPassword == "enc:$rawPassword"
    }

    private val password = "long-enough-passphrase"

    private fun service(
        users: Users,
        tx: InTx,
    ) = AdminBootstrapApplicationService(users, users, PlainEncoder, tx, Dispatchers.Unconfined)

    private fun setUp(
        active: Map<String, Boolean> = emptyMap(),
        withdrawn: Set<String> = emptySet(),
        failSave: Boolean = false,
    ): Pair<Users, AdminBootstrapApplicationService> {
        val tx = InTx()
        val users = Users(tx, active.toMutableMap(), withdrawn.toMutableSet(), failSave)
        return users to service(users, tx)
    }

    @Test
    fun `bootstrap saves and promotes in one transaction`() =
        runBlocking {
            val (users, admins) = setUp()
            assertEquals(AdminCreation.CREATED, admins.bootstrapAdmin(" Root@Example.com ", password))
            assertEquals(mapOf("root@example.com" to true), users.active)
        }

    @Test
    fun `bootstrap does nothing once an admin exists`() =
        runBlocking {
            val (users, admins) = setUp(active = mapOf("first@example.com" to true))
            assertEquals(AdminCreation.ADMIN_EXISTS, admins.bootstrapAdmin("second@example.com", password))
            assertEquals(setOf("first@example.com"), users.active.keys)
        }

    @Test
    fun `bootstrap leaves an existing or withdrawn member alone`() =
        runBlocking {
            val (users, admins) = setUp(active = mapOf("kim@example.com" to false), withdrawn = setOf("gone@example.com"))
            assertEquals(AdminCreation.EMAIL_TAKEN, admins.bootstrapAdmin("kim@example.com", password))
            assertEquals(AdminCreation.EMAIL_TAKEN, admins.bootstrapAdmin("gone@example.com", password))
            assertEquals(mapOf("kim@example.com" to false), users.active)
        }

    @Test
    fun `the seed needs a database with no members, withdrawn ones included`() =
        runBlocking {
            assertEquals(
                AdminCreation.NOT_EMPTY,
                setUp(withdrawn = setOf("gone@example.com")).second.seedAdmin("admin@example.com", password),
            )
            val (users, admins) = setUp()
            assertEquals(AdminCreation.CREATED, admins.seedAdmin("admin@example.com", password))
            assertEquals(AdminCreation.NOT_EMPTY, admins.seedAdmin("admin@example.com", password))
            assertEquals(mapOf("admin@example.com" to true), users.active)
        }

    @Test
    fun `a lost race on the email reports it as taken`() =
        runBlocking {
            val (_, admins) = setUp(failSave = true)
            assertEquals(AdminCreation.EMAIL_TAKEN, admins.bootstrapAdmin("root@example.com", password))
        }

    @Test
    fun `other integrity failures propagate`() {
        val tx = InTx()
        val users =
            object : UserQueryPort by Users(tx), UserCommandPort by Users(tx) {
                override fun save(data: User): User = throw DataIntegrityViolationException("check constraint")
            }
        val admins = AdminBootstrapApplicationService(users, users, PlainEncoder, tx, Dispatchers.Unconfined)
        assertThrows<DataIntegrityViolationException> { runBlocking { admins.bootstrapAdmin("root@example.com", password) } }
    }

    @Test
    fun `the service checks the email and password itself`() {
        val (users, admins) = setUp()
        assertThrows<IllegalArgumentException> { runBlocking { admins.bootstrapAdmin("root@example.com", "short") } }
        assertThrows<IllegalArgumentException> { runBlocking { admins.seedAdmin("root@localhost", password) } }
        assertTrue(users.active.isEmpty())
    }
}
