package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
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
import com.matoo.user.support.NoopTxExecutor
import com.matoo.user.support.RecordingTermsPort
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Security regression test (defect 1): signupLocal must reject with CONFLICT an email that already has an active account,
 * and must never save or overwrite the existing account's password on the way.
 *
 * An application service unit test with port/out replaced by hand-written fakes (no external infrastructure).
 * Fakes instead of a mocking framework: to check the suspend + withContext path deterministically
 * and to record explicitly that "save was not called".
 */
class UserApplicationServiceSignupLocalTest {
    /** Deterministic fake that encodes the raw request password with an "enc:" prefix. */
    private class FakePasswordEncoder : PasswordEncoder {
        override fun encode(rawPassword: CharSequence?): String = "enc:$rawPassword"

        override fun matches(
            rawPassword: CharSequence?,
            encodedPassword: String?,
        ): Boolean = encodedPassword == "enc:$rawPassword"
    }

    /** Fake that injects the findByEmail result and records save calls. */
    private class FakePorts(
        private val existing: User?,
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

        override fun findByEmail(email: String): User? = existing?.takeIf { it.email == email }

        override fun findById(id: IdType): User? = existing?.takeIf { it.userId == id }

        override fun existsActiveAdmin(): Boolean = false

        override fun hasAnyUser(): Boolean = false

        override fun existsByEmail(email: String): Boolean = existing?.email == email

        override fun findRestorable(
            email: String,
            since: java.time.Instant,
        ): Restorable? = null

        override fun save(data: User): User = data.also { saved.add(it) }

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

    private fun service(ports: FakePorts) =
        UserApplicationService(ports, ports, FakePasswordEncoder(), NoopTxExecutor(), RecordingTermsPort(), FakeUploadedPhotos())

    @Test
    fun `signupLocal rejects an already-registered active email with 409 CONFLICT`() {
        val existing =
            User.retrieve(
                userId = "u-existing",
                email = "taken@example.com",
                password = "enc:ORIGINAL",
                name = null,
                createdAt = Instant.now(),
                providers = setOf(Provider(providerId = "p-1", providerKey = ProviderKey.LOCAL, providerUid = "u-existing")),
            )
        val ports = FakePorts(existing)

        val ex =
            assertFailsWith<DomainException> {
                runBlocking {
                    service(ports).signupLocal(
                        LocalSignupCommand(email = "taken@example.com", password = "newpass1!", name = "attacker"),
                    )
                }
            }

        assertEquals(ErrorCode.CONFLICT, ex.errorCode)
        assertTrue(ex.message?.contains("EMAIL_ALREADY_REGISTERED") == true)
        // Core: on conflict nothing is saved, so the existing password is kept.
        assertTrue(ports.saved.isEmpty(), "save must not be called when the email already exists")
        assertEquals("enc:ORIGINAL", existing.encodedPassword())
    }

    @Test
    fun `signupLocal saves a new local user when the email is free`() {
        val ports = FakePorts(existing = null)

        val result =
            runBlocking {
                service(ports).signupLocal(
                    LocalSignupCommand(email = " Fresh@Example.com ", password = "secret12!", name = "kim"),
                )
            }

        assertEquals("fresh@example.com", result.email)
        assertEquals("kim", result.nickname)
        assertEquals(1, ports.saved.size)
        val saved = ports.saved.single()
        assertEquals("fresh@example.com", saved.email)
        assertTrue(saved.hasProvider(ProviderKey.LOCAL))
        assertEquals("enc:secret12!", saved.encodedPassword())
    }
}
