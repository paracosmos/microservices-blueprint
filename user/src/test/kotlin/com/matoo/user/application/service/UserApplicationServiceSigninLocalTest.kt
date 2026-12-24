package com.matoo.user.application.service

import com.matoo.core.constant.IdType
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.OAuthSignin
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.PasswordChange
import com.matoo.user.application.model.PasswordReset
import com.matoo.user.application.model.Restorable
import com.matoo.user.application.model.SignInMethodsView
import com.matoo.user.application.port.out.UserCommandPort
import com.matoo.user.application.port.out.UserQueryPort
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.provider.Provider
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.LinkOutcome
import com.matoo.user.domain.model.user.UnlinkOutcome
import com.matoo.user.domain.model.user.User
import com.matoo.user.support.FakeUploadedPhotos
import com.matoo.user.support.NoopTxExecutor
import com.matoo.user.support.RecordingTermsPort
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sign-in answers the same way for an unknown email, a wrong password and an OAuth-only account. */
class UserApplicationServiceSigninLocalTest {
    /** Counts hash checks, so an unknown email can be shown to cost one too. */
    private class CountingEncoder : PasswordEncoder {
        var checks = 0

        override fun encode(rawPassword: CharSequence?): String = "enc:$rawPassword"

        override fun upgradeEncoding(encodedPassword: String?): Boolean = encodedPassword?.startsWith("old:") == true

        override fun matches(
            rawPassword: CharSequence?,
            encodedPassword: String?,
        ): Boolean {
            checks++
            return encodedPassword == "enc:$rawPassword" || encodedPassword == "old:$rawPassword"
        }
    }

    private class Ports(
        vararg users: User,
    ) : UserQueryPort,
        UserCommandPort {
        private val byEmail = users.associateBy { it.email }
        val saved = mutableListOf<User>()
        val passwordUpdates = mutableListOf<Triple<IdType, String, String>>()
        val changedAt = mutableListOf<Instant?>()
        var updateWins = true
        val identities = mutableMapOf<Pair<ProviderKey, String>, User>()

        override fun findByIdentity(
            provider: ProviderKey,
            providerUid: String,
        ): User? =
            identities[provider to providerUid]
                ?: byEmail.values.firstOrNull { u -> u.providers().any { it.providerKey == provider && it.providerUid == providerUid } }

        val unlinked = mutableListOf<Pair<IdType, ProviderKey>>()

        override fun lockActive(userId: IdType): Boolean = true

        override fun verifyEmail(
            userId: IdType,
            at: Instant,
        ): Boolean = error("not used")

        override fun unlinkIdentity(
            userId: IdType,
            provider: ProviderKey,
        ): Boolean = unlinked.add(userId to provider)

        override fun findByEmail(email: String): User? = byEmail[email]

        override fun findById(id: IdType): User? = byEmail.values.firstOrNull { it.userId == id }

        override fun existsActiveAdmin(): Boolean = false

        override fun hasAnyUser(): Boolean = false

        override fun existsByEmail(email: String): Boolean = email in byEmail

        override fun findRestorable(
            email: String,
            since: java.time.Instant,
        ): Restorable? = null

        var saveConflicts = false

        override fun save(data: User): User {
            if (saveConflicts) throw DataIntegrityViolationException("duplicate key")
            return data.also { saved += it }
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
        ): Boolean {
            passwordUpdates += Triple(userId, oldHash, newHash)
            this.changedAt += changedAt
            return updateWins
        }
    }

    private fun user(
        id: String,
        email: String,
        password: String?,
        role: String? = null,
        verified: Boolean = false,
        providers: Set<Provider> = emptySet(),
    ) = User.retrieve(
        userId = id,
        email = email,
        password = password,
        name = "kim",
        createdAt = Instant.now(),
        providers = providers,
        role = role,
        emailVerifiedAt = if (verified) Instant.now() else null,
    )

    private val encoder = CountingEncoder()
    private val commands = Ports()
    private val queries =
        Ports(
            user("u-1", "kim@example.com", "enc:long-enough-passphrase", role = "admin"),
            user("u-2", "oauth@example.com", null),
            user("u-3", "legacy@example.com", "old:long-enough-passphrase"),
            user("u-4", "lee@example.com", null, verified = true, providers = setOf(Provider.oauth(ProviderKey.GITHUB, "gh-9"))),
        )
    private val service =
        UserApplicationService(
            commands,
            queries,
            encoder,
            NoopTxExecutor(),
            RecordingTermsPort(),
            FakeUploadedPhotos(),
        )

    private fun signIn(
        email: String,
        password: String,
    ) = runBlocking { service.signinLocal(LocalSigninCommand(email, password)) }

    @Test
    fun `the right password signs in with the role, after trimming and lowercasing the email`() {
        val member = signIn(" Kim@Example.com ", "long-enough-passphrase")
        assertEquals("u-1", member?.userId)
        assertEquals("admin", member?.role)
    }

    @Test
    fun `unknown email, wrong password and an OAuth-only account all give null after one hash check`() {
        for ((email, password) in listOf(
            "nobody@example.com" to "long-enough-passphrase",
            "kim@example.com" to "wrong",
            "oauth@example.com" to "long-enough-passphrase",
        )) {
            val before = encoder.checks
            assertNull(signIn(email, password))
            assertEquals(before + 1, encoder.checks, email)
        }
    }

    @Test
    fun `a legacy hash is replaced after a successful sign-in`() {
        assertEquals("u-3", signIn("legacy@example.com", "long-enough-passphrase")?.userId)
        assertEquals(Triple("u-3", "old:long-enough-passphrase", "enc:long-enough-passphrase"), commands.passwordUpdates.single())
        assertEquals(null, commands.changedAt.single(), "a rehash is not a password change")
        signIn("kim@example.com", "long-enough-passphrase")
        assertEquals(1, commands.passwordUpdates.size, "a current hash is not rewritten")
    }

    @Test
    fun `a password check changes nothing`() =
        runBlocking {
            assertEquals(null, service.checkPassword("u-1", "long-enough-passphrase"))
            assertEquals(PasswordChange.WRONG_PASSWORD, service.checkPassword("u-1", "wrong"))
            assertEquals(PasswordChange.NO_PASSWORD, service.checkPassword("u-2", "x"))
            assertEquals(PasswordChange.NOT_FOUND, service.checkPassword("u-9", "x"))
            assertEquals(emptyList(), commands.passwordUpdates)
        }

    @Test
    fun `password change replaces only the hash it checked`() =
        runBlocking {
            assertEquals(PasswordChange.CHANGED, service.changePassword("u-1", "long-enough-passphrase", "another-long-passphrase"))
            assertEquals(
                Triple("u-1", "enc:long-enough-passphrase", "enc:another-long-passphrase"),
                commands.passwordUpdates.single(),
            )
            assertEquals(PasswordChange.WRONG_PASSWORD, service.changePassword("u-1", "wrong", "another-long-passphrase"))
            assertEquals(PasswordChange.NO_PASSWORD, service.changePassword("u-2", "x", "another-long-passphrase"))
            assertEquals(PasswordChange.NOT_FOUND, service.changePassword("u-9", "x", "another-long-passphrase"))
            commands.updateWins = false
            assertEquals(
                PasswordChange.WRONG_PASSWORD,
                service.changePassword("u-1", "long-enough-passphrase", "another-long-passphrase"),
                "a parallel change won",
            )
        }

    @Test
    fun `an OAuth sign-in finds the member by provider account before the email`() {
        queries.identities[ProviderKey.GOOGLE to "sub-2"] = checkNotNull(queries.findById("u-2"))

        val member = oauth("changed@example.com", ProviderKey.GOOGLE, "sub-2")

        assertEquals("u-2", (member as OAuthSignin.SignedIn).member.userId)
    }

    private fun oauth(
        email: String,
        provider: ProviderKey,
        uid: String,
    ) = runBlocking { service.signinOAuth(OAuthSigninCommand(email, provider, uid)) }

    @Test
    fun `an OAuth sign-in never links an account whose email was not verified`() {
        val outcome = oauth("kim@example.com", ProviderKey.GITHUB, "gh-1")

        assertEquals(OAuthSignin.LinkRequired("u-1"), outcome)
        assertTrue(commands.saved.isEmpty(), "nothing is linked or created")
    }

    @Test
    fun `an OAuth sign-in joins the verified account that holds the email`() {
        val outcome = oauth("LEE@example.com", ProviderKey.GOOGLE, "g-1")

        assertEquals("u-4", (outcome as OAuthSignin.SignedIn).member.userId)
        val saved = commands.saved.single()
        assertEquals(listOf(ProviderKey.GITHUB, ProviderKey.GOOGLE), saved.oauthProviders())
        assertEquals("u-4", (oauth("lee@example.com", ProviderKey.GOOGLE, "g-1") as OAuthSignin.SignedIn).member.userId)
    }

    @Test
    fun `linking after a password sign-in verifies the email, another email does not`() {
        val kim = checkNotNull(queries.findById("u-1"))
        val other = runBlocking { service.linkOAuth("u-1", OAuthSigninCommand("someone@example.com", ProviderKey.GITHUB, "gh-5")) }
        assertEquals(LinkOutcome.LINKED, other)
        assertTrue(!kim.isEmailVerified(), "another email proves nothing about this one")

        val same = runBlocking { service.linkOAuth("u-1", OAuthSigninCommand("kim@example.com", ProviderKey.GOOGLE, "g-5")) }
        assertEquals(LinkOutcome.LINKED, same)
        assertTrue(kim.isEmailVerified())
    }

    @Test
    fun `linking refuses an identity of another member and a second account of a provider`() {
        val taken = runBlocking { service.linkOAuth("u-1", OAuthSigninCommand("lee@example.com", ProviderKey.GITHUB, "gh-9")) }
        assertEquals(LinkOutcome.TAKEN_BY_OTHER, taken)
        val second = runBlocking { service.linkOAuth("u-4", OAuthSigninCommand("lee@example.com", ProviderKey.GITHUB, "gh-10")) }
        assertEquals(LinkOutcome.PROVIDER_IN_USE, second)
        val again = runBlocking { service.linkOAuth("u-4", OAuthSigninCommand("lee@example.com", ProviderKey.GITHUB, "gh-9")) }
        assertEquals(LinkOutcome.LINKED, again)
    }

    @Test
    fun `unlinking keeps one way to sign in`() {
        assertEquals(UnlinkOutcome.LAST_METHOD, runBlocking { service.unlinkOAuth("u-4", ProviderKey.GITHUB) })
        assertEquals(UnlinkOutcome.NOT_LINKED, runBlocking { service.unlinkOAuth("u-4", ProviderKey.GOOGLE) })
        runBlocking { service.linkOAuth("u-1", OAuthSigninCommand("kim@example.com", ProviderKey.GOOGLE, "g-6")) }
        assertEquals(UnlinkOutcome.REMOVED, runBlocking { service.unlinkOAuth("u-1", ProviderKey.GOOGLE) }, "a password remains")
        assertEquals(listOf("u-1" to ProviderKey.GOOGLE), commands.unlinked)
        assertEquals(
            SignInMethodsView(password = false, emailVerified = true, providers = listOf("github")),
            runBlocking { service.signInMethods("u-4") },
        )
    }

    @Test
    fun `an OAuth sign-in with a new email creates a verified member`() {
        val member = oauth("new@example.com", ProviderKey.GITHUB, "gh-2")

        assertEquals((member as OAuthSignin.SignedIn).member.userId, commands.saved.single().userId)
        assertEquals("new@example.com", commands.saved.single().email)
        assertTrue(commands.saved.single().isEmailVerified())
    }

    @Test
    fun `an OAuth sign-in for the identity of a withdrawn member is 401`() {
        commands.saveConflicts = true

        val refused =
            assertFailsWith<DomainException> {
                runBlocking { service.signinOAuth(OAuthSigninCommand("free@example.com", ProviderKey.GITHUB, "gh-3")) }
            }

        assertEquals(ErrorCode.UNAUTHORIZED, refused.errorCode)
    }
}
