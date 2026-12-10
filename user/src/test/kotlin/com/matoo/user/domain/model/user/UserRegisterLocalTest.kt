package com.matoo.user.domain.model.user

import com.matoo.user.domain.model.provider.Provider
import com.matoo.user.domain.model.provider.ProviderKey
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Security regression test (defect 1): no password overwrite (account takeover) on re-registration.
 *
 * registerLocal used to overwrite an existing LOCAL password unconditionally, so an anonymous re-registration
 * could reset someone else's password. After the fix, the domain invariant rejects registerLocal when a LOCAL provider
 * already exists and never changes the password.
 *
 * A pure domain unit test with no external infrastructure.
 */
class UserRegisterLocalTest {
    @Test
    fun `registerLocal on a fresh account sets password and adds LOCAL provider`() {
        val user = User.create(userId = "u-1", email = "a@example.com", name = "kim")

        user.registerLocal(encodedPassword = "ENC_NEW")

        assertEquals("ENC_NEW", user.encodedPassword())
        assertTrue(user.hasProvider(ProviderKey.LOCAL))
    }

    @Test
    fun `registerLocal twice is rejected and never overwrites the existing password`() {
        val user = User.create(userId = "u-2", email = "b@example.com", name = null)
        user.registerLocal(encodedPassword = "ENC_ORIGINAL")

        val ex =
            assertFailsWith<IllegalArgumentException> {
                user.registerLocal(encodedPassword = "ENC_ATTACKER")
            }

        assertEquals("local provider already registered", ex.message)
        // Core: even when the second registration fails, the original password never changes.
        assertEquals("ENC_ORIGINAL", user.encodedPassword())
    }

    @Test
    fun `registerLocal on an account that already has a LOCAL provider keeps the stored password`() {
        // Restore an account that already has a LOCAL password with retrieve (reproduces the takeover scenario).
        val existingLocal =
            Provider(
                providerId = "p-1",
                providerKey = ProviderKey.LOCAL,
                providerUid = "u-3",
            )
        val user =
            User.retrieve(
                userId = "u-3",
                email = "c@example.com",
                password = "ENC_STORED",
                name = null,
                createdAt = Instant.now(),
                providers = setOf(existingLocal),
            )

        assertFailsWith<IllegalArgumentException> {
            user.registerLocal(encodedPassword = "ENC_ATTACKER")
        }

        assertEquals("ENC_STORED", user.encodedPassword())
    }
}
