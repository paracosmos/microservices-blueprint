package com.matoo.auth.application.service

import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.port.out.ExternalSignIn
import com.matoo.auth.application.port.out.LinkResult
import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.OAuthClientPort
import com.matoo.auth.application.port.out.PasswordChangeResult
import com.matoo.auth.application.port.out.PendingLink
import com.matoo.auth.application.port.out.PendingLinkPort
import com.matoo.auth.application.port.out.RefreshTokenPort
import com.matoo.auth.application.port.out.SignInMethods
import com.matoo.auth.application.port.out.SignInThrottlePort
import com.matoo.auth.application.port.out.ThrottleKey
import com.matoo.auth.application.port.out.TokenProviderPort
import com.matoo.auth.domain.model.IssuedToken
import com.matoo.auth.domain.model.Member
import com.matoo.auth.domain.model.OAuthOutcome
import com.matoo.auth.domain.model.OAuthUserInfo
import com.matoo.auth.domain.model.RotateResult
import com.matoo.auth.domain.service.AuthDomainService
import com.matoo.core.dto.OAuthProvider
import com.matoo.core.dto.user.OAuthSigninRequest
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.TooManyRequestsException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/** Sign-in, refresh, sign-out and OAuth orchestration against in-memory fakes. */
class AuthApplicationServiceTest {
    private class Members : MemberPort {
        val byId = mutableMapOf("m-1" to Member("m-1"), "admin-1" to Member("admin-1", "admin"))
        var oauthRequest: OAuthSigninRequest? = null

        override suspend fun verify(
            email: String,
            password: String,
        ): Member? =
            when {
                email == "kim@example.com" && password == "long-enough-passphrase" -> byId["m-1"]
                email == "admin@example.com" && password == "long-enough-passphrase" -> byId["admin-1"]
                else -> null
            }

        /** Emails of accounts that need a sign-in before a provider is linked. */
        val unverified = mutableMapOf("unverified@example.com" to "m-1")
        val links = mutableListOf<Pair<String, OAuthSigninRequest>>()

        override suspend fun signinOAuth(body: OAuthSigninRequest): ExternalSignIn {
            oauthRequest = body
            unverified[body.email.value]?.let { return ExternalSignIn.LinkRequired(it) }
            return ExternalSignIn.SignedIn(byId.getValue("m-1"))
        }

        override suspend fun linkOAuth(
            memberId: String,
            body: OAuthSigninRequest,
        ): LinkResult {
            if (links.any { it.second.providerUid == body.providerUid && it.first != memberId }) return LinkResult.TAKEN_BY_OTHER
            links += memberId to body
            return LinkResult.DONE
        }

        override suspend fun signInMethods(memberId: String): SignInMethods? =
            byId[memberId]?.let { SignInMethods(memberId in passwords, links.filter { it.first == memberId }.map { "google" }) }

        override suspend fun unlinkOAuth(
            memberId: String,
            provider: OAuthProvider,
        ): LinkResult = if (memberId in passwords) LinkResult.DONE else LinkResult.LAST_METHOD

        override suspend fun active(memberId: String): Member? = byId[memberId]

        val passwords = mutableMapOf("m-1" to "long-enough-passphrase")

        override suspend fun changePassword(
            memberId: String,
            current: String,
            new: String,
        ): PasswordChangeResult {
            if (memberId !in byId) return PasswordChangeResult.NOT_FOUND
            val stored = passwords[memberId] ?: return PasswordChangeResult.NO_PASSWORD
            if (stored != current) return PasswordChangeResult.WRONG_PASSWORD
            passwords[memberId] = new
            return PasswordChangeResult.CHANGED
        }
    }

    /** Spent tokens are remembered; no grace window. */
    private class MemoryStore :
        RefreshTokenPort,
        SignInThrottlePort,
        PendingLinkPort {
        val pending = mutableMapOf<String, PendingLink>()

        override suspend fun save(link: PendingLink): String = "link-${next++}".also { pending[it] = link }

        override suspend fun take(token: String): PendingLink? = pending.remove(token)

        private var next = 0
        val live = mutableMapOf<String, String>()
        val used = mutableSetOf<String>()
        val attempts = mutableMapOf<ThrottleKey, Int>()
        var failRevoke = false

        override suspend fun issue(memberId: String): IssuedToken {
            val token = "rt-${next++}"
            live[token] = memberId
            return IssuedToken(token, 60)
        }

        override suspend fun rotate(token: String): RotateResult {
            val memberId = live.remove(token) ?: return if (token in used) RotateResult.Reused else RotateResult.Invalid
            used += token
            return RotateResult.Rotated(memberId, issue(memberId))
        }

        override suspend fun revoke(token: String) {
            live.remove(token)
        }

        override suspend fun revokeMember(memberId: String) {
            check(!failRevoke) { "redis down" }
            live.values.removeAll { it == memberId }
        }

        override suspend fun attempt(key: ThrottleKey): Long? {
            val n = attempts.merge(key, 1, Int::plus)!!
            return if (n > 3) 60 else null
        }

        override suspend fun reset(key: ThrottleKey) {
            attempts.remove(key)
        }
    }

    private val tokens = TokenProviderPort { member -> IssuedToken("access:${member.id}:${member.role}", 900) }

    private val oauthClient =
        OAuthClientPort { _, _, provider, _ ->
            OAuthUserInfo(id = "ext-99", email = "oauth@example.com", provider = provider, name = "Kim")
        }

    private val members = Members()
    private val store = MemoryStore()
    private val service = AuthApplicationService(AuthDomainService(), tokens, members, oauthClient, store, store, store)

    @Test
    fun `sign-in issues an access token with the role and a refresh token`() =
        runBlocking {
            val session = service.signIn("admin@example.com", "long-enough-passphrase")
            assertEquals("access:admin-1:admin", session.access.token)
            assertEquals(900, session.access.expiresIn)
            assertEquals("admin-1", store.live[session.refresh.token])
        }

    @Test
    fun `unknown email and wrong password get the same 401`() {
        for ((email, password) in listOf("nobody@example.com" to "long-enough-passphrase", "kim@example.com" to "wrong")) {
            val e = assertFailsWith<DomainException> { runBlocking { service.signIn(email, password) } }
            assertEquals(ErrorCode.UNAUTHORIZED, e.errorCode)
        }
    }

    @Test
    fun `too many attempts lock the email even for the right password, and success resets the count`() {
        runBlocking { service.signIn("kim@example.com", "long-enough-passphrase") }
        repeat(3) { assertFailsWith<DomainException> { runBlocking { service.signIn("kim@example.com", "nope") } } }
        val e = assertFailsWith<TooManyRequestsException> { runBlocking { service.signIn("kim@example.com", "long-enough-passphrase") } }
        assertEquals(60, e.retryAfterSecs)
    }

    @Test
    fun `refresh rotates, and a spent token is rejected`() =
        runBlocking {
            val first = service.signIn("kim@example.com", "long-enough-passphrase").refresh.token
            val second = service.refresh(first)
            assertNotEquals(first, second.refresh.token)
            assertEquals("access:m-1:null", second.access.token)
            val e = assertFailsWith<DomainException> { service.refresh(first) }
            assertEquals(ErrorCode.UNAUTHORIZED, e.errorCode)
        }

    @Test
    fun `refresh for a withdrawn member is 401 and ends the session`() =
        runBlocking {
            val first = service.signIn("kim@example.com", "long-enough-passphrase").refresh.token
            members.byId.remove("m-1")
            assertFailsWith<DomainException> { service.refresh(first) }
            assertEquals(emptyMap(), store.live)
        }

    @Test
    fun `sign-out revokes the refresh token`() =
        runBlocking {
            val token = service.signIn("kim@example.com", "long-enough-passphrase").refresh.token
            service.signOut(token)
            assertFailsWith<DomainException> { service.refresh(token) }
            service.signOut("never-issued")
        }

    @Test
    fun `oauth needs an RFC 7636 verifier and passes the provider identity on`() {
        val bad = OAuthRequestModel(code = "c", codeVerifier = "short", provider = OAuthProvider.GOOGLE)
        val e = assertFailsWith<DomainException> { runBlocking { service.oauth(bad) } }
        assertEquals(ErrorCode.BAD_REQUEST, e.errorCode)

        val ok = bad.copy(codeVerifier = "a".repeat(43))
        val session = runBlocking { service.oauth(ok) } as OAuthOutcome.Tokens
        assertEquals("access:m-1:null", session.tokens.access.token)
        assertEquals("ext-99", members.oauthRequest?.providerUid)
        assertEquals("Kim", members.oauthRequest?.providerName)
    }

    @Test
    fun `an unverified holder gets a link token that links at its own password sign-in only`() =
        runBlocking {
            val unverifiedClient =
                OAuthClientPort { _, _, provider, _ ->
                    OAuthUserInfo(id = "g-7", email = "unverified@example.com", provider = provider, name = "Kim")
                }
            val linking = AuthApplicationService(AuthDomainService(), tokens, members, unverifiedClient, store, store, store)
            val model = OAuthRequestModel(code = "c", codeVerifier = "a".repeat(43), provider = OAuthProvider.GOOGLE)
            val outcome = linking.oauth(model) as OAuthOutcome.LinkRequired
            assertEquals(OAuthProvider.GOOGLE, outcome.provider)
            assertEquals(PendingLink("m-1", OAuthProvider.GOOGLE, "g-7", "unverified@example.com"), store.pending[outcome.linkToken])

            assertFailsWith<DomainException> { linking.signIn("kim@example.com", "wrong", outcome.linkToken) }
            assertEquals(emptyList(), members.links, "a wrong password links nothing")

            val session = linking.signIn("kim@example.com", "long-enough-passphrase", outcome.linkToken)
            assertEquals(OAuthProvider.GOOGLE, session.linkedProvider)
            assertEquals(
                "g-7",
                members.links
                    .single()
                    .second
                    .providerUid,
            )
            assertEquals(
                null,
                linking
                    .signIn("kim@example.com", "long-enough-passphrase", outcome.linkToken)
                    .linkedProvider,
            )

            store.pending["other"] = PendingLink("admin-1", OAuthProvider.GITHUB, "gh-1", "a@example.com")
            assertEquals(null, linking.signIn("kim@example.com", "long-enough-passphrase", "other").linkedProvider)
            assertEquals(1, members.links.size, "another member's token links nothing")
        }

    @Test
    fun `linking and unlinking map their results to statuses`() =
        runBlocking {
            val model = OAuthRequestModel(code = "c", codeVerifier = "a".repeat(43), provider = OAuthProvider.GOOGLE)
            service.linkOAuth("m-1", model)
            val taken = assertFailsWith<DomainException> { service.linkOAuth("admin-1", model) }
            assertEquals(ErrorCode.CONFLICT, taken.errorCode)
            assertEquals(SignInMethods(true, listOf("google")), service.signInMethods("m-1"))
            service.unlinkOAuth("m-1", OAuthProvider.GOOGLE)
            val last = assertFailsWith<DomainException> { service.unlinkOAuth("admin-1", OAuthProvider.GOOGLE) }
            assertEquals(ErrorCode.CONFLICT, last.errorCode)
            val gone = assertFailsWith<DomainException> { service.signInMethods("nobody") }
            assertEquals(ErrorCode.UNAUTHORIZED, gone.errorCode)
        }

    @Test
    fun `password change ends every session and resets only its own counter`() =
        runBlocking {
            val a = service.signIn("kim@example.com", "long-enough-passphrase").refresh.token
            service.signIn("kim@example.com", "long-enough-passphrase")
            assertFailsWith<DomainException> { service.signIn("kim@example.com", "nope") }
            service.changePassword("m-1", "long-enough-passphrase", "another-long-passphrase")
            assertEquals(emptyMap(), store.live)
            assertFailsWith<DomainException> { service.refresh(a) }
            assertEquals(1, store.attempts[ThrottleKey.SignIn("kim@example.com")])
            assertEquals(null, store.attempts[ThrottleKey.PasswordChange("m-1")])
        }

    @Test
    fun `password change maps each failure to its status`() {
        val cases =
            listOf(
                Triple("m-1", "wrong", ErrorCode.FORBIDDEN),
                Triple("admin-1", "x", ErrorCode.CONFLICT),
                Triple("gone", "x", ErrorCode.UNAUTHORIZED),
            )
        for ((id, current, code) in cases) {
            val e = assertFailsWith<DomainException> { runBlocking { service.changePassword(id, current, "another-long-passphrase") } }
            assertEquals(code, e.errorCode)
        }
    }

    @Test
    fun `password change is throttled per member`() {
        repeat(3) { assertFailsWith<DomainException> { runBlocking { service.changePassword("m-1", "wrong", "another-long-passphrase") } } }
        assertFailsWith<TooManyRequestsException> {
            runBlocking { service.changePassword("m-1", "long-enough-passphrase", "another-long-passphrase") }
        }
        runBlocking { service.signIn("kim@example.com", "long-enough-passphrase") }
    }

    @Test
    fun `a failed session revoke after the change is 503`() {
        store.failRevoke = true
        val e =
            assertFailsWith<DomainException> {
                runBlocking { service.changePassword("m-1", "long-enough-passphrase", "another-long-passphrase") }
            }
        assertEquals(ErrorCode.SERVICE_UNAVAILABLE, e.errorCode)
        assertEquals("another-long-passphrase", members.passwords["m-1"])
    }
}
