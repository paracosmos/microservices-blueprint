package com.matoo.auth.application.service

import com.matoo.auth.adapter.out.crypto.AesGcmSecretSealer
import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.model.OAuthSigninRequest
import com.matoo.auth.application.port.out.ExternalSignIn
import com.matoo.auth.application.port.out.LinkResult
import com.matoo.auth.application.port.out.LocalSignInPort
import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.MfaAccount
import com.matoo.auth.application.port.out.MfaChallenge
import com.matoo.auth.application.port.out.MfaStorePort
import com.matoo.auth.application.port.out.OAuthClientPort
import com.matoo.auth.application.port.out.PasswordChangeResult
import com.matoo.auth.application.port.out.PendingLink
import com.matoo.auth.application.port.out.PendingLinkPort
import com.matoo.auth.application.port.out.RefreshTokenPort
import com.matoo.auth.application.port.out.SignInMethods
import com.matoo.auth.application.port.out.SignInThrottlePort
import com.matoo.auth.application.port.out.StoredTotp
import com.matoo.auth.application.port.out.ThrottleKey
import com.matoo.auth.application.port.out.TokenProviderPort
import com.matoo.auth.domain.model.IssuedToken
import com.matoo.auth.domain.model.Member
import com.matoo.auth.domain.model.OAuthOutcome
import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.auth.domain.model.OAuthUserInfo
import com.matoo.auth.domain.model.RotateResult
import com.matoo.auth.domain.model.SessionTokens
import com.matoo.auth.domain.model.SignInOutcome
import com.matoo.auth.domain.service.AuthDomainService
import com.matoo.auth.domain.service.Totp
import com.matoo.auth.infrastructure.config.AuthProperties
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.LockedException
import com.matoo.core.support.exception.TooManyRequestsException
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sign-in, refresh, sign-out and OAuth orchestration against in-memory fakes. */
private const val PHOTO = "https://lh3.googleusercontent.com/a"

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

        override fun acceptsLocale(locale: String): Boolean = locale in setOf("ko", "en")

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
            byId[memberId]?.let {
                SignInMethods(
                    memberId in passwords,
                    emailVerified = true,
                    links.filter { it.first == memberId }.map { "google" },
                )
            }

        override suspend fun unlinkOAuth(
            memberId: String,
            provider: OAuthProvider,
        ): LinkResult = if (memberId in passwords) LinkResult.DONE else LinkResult.LAST_METHOD

        override suspend fun active(memberId: String): Member? = byId[memberId]

        val totp = mutableMapOf<String, StoredTotp>()
        val lastStep = mutableMapOf<String, Long>()

        /** Recovery code hashes by member, with whether each was used. */
        val codes = mutableMapOf<String, MutableMap<String, Boolean>>()

        override suspend fun mfaAccount(memberId: String): MfaAccount? =
            byId[memberId]?.let { id ->
                MfaAccount("$memberId@example.com", totp[memberId], codes[id.id]?.count { !it.value } ?: 0)
            }

        override suspend fun enableTotp(
            memberId: String,
            totp: StoredTotp,
            step: Long,
            recoveryHashes: List<String>,
        ): Boolean {
            if (memberId !in byId || memberId in this.totp) return false
            this.totp[memberId] = totp
            lastStep[memberId] = step
            codes[memberId] = recoveryHashes.associateWith { false }.toMutableMap()
            return true
        }

        override suspend fun disableTotp(memberId: String): Boolean {
            codes.remove(memberId)
            lastStep.remove(memberId)
            return totp.remove(memberId) != null
        }

        override suspend fun spendTotpStep(
            memberId: String,
            step: Long,
        ): Boolean {
            if (memberId !in totp || (lastStep[memberId] ?: -1) >= step) return false
            lastStep[memberId] = step
            return true
        }

        override suspend fun spendRecoveryCode(
            memberId: String,
            hash: String,
        ): Boolean {
            val mine = codes[memberId] ?: return false
            if (mine[hash] != false) return false
            mine[hash] = true
            return true
        }

        override suspend fun replaceRecoveryCodes(
            memberId: String,
            hashes: List<String>,
        ): Boolean {
            if (memberId !in totp) return false
            codes[memberId] = hashes.associateWith { false }.toMutableMap()
            return true
        }

        val passwords = mutableMapOf("m-1" to "long-enough-passphrase")

        override suspend fun passwordMatches(
            memberId: String,
            current: String,
        ): PasswordChangeResult? {
            if (memberId !in byId) return PasswordChangeResult.NOT_FOUND
            val stored = passwords[memberId] ?: return PasswordChangeResult.NO_PASSWORD
            return PasswordChangeResult.WRONG_PASSWORD.takeIf { stored != current }
        }

        override suspend fun changePassword(
            memberId: String,
            current: String,
            new: String,
        ): PasswordChangeResult {
            passwordMatches(memberId, current)?.let { return it }
            passwords[memberId] = new
            return PasswordChangeResult.CHANGED
        }
    }

    /** Spent tokens are remembered; no grace window. */
    private class MemoryStore :
        RefreshTokenPort,
        SignInThrottlePort,
        PendingLinkPort,
        MfaStorePort {
        val challenges = mutableMapOf<String, MfaChallenge>()
        val enrollments = mutableMapOf<String, String>()

        override suspend fun saveChallenge(
            challenge: MfaChallenge,
            ttlSecs: Long,
        ): String = "mfa-${next++}".also { challenges[it] = challenge }

        override suspend fun challenge(token: String): MfaChallenge? = challenges[token]

        override suspend fun endChallenge(token: String): Boolean = challenges.remove(token) != null

        override suspend fun saveEnrollment(
            memberId: String,
            sealed: String,
            ttlSecs: Long,
        ) {
            enrollments[memberId] = sealed
        }

        override suspend fun enrollment(memberId: String): String? = enrollments[memberId]

        override suspend fun endEnrollment(memberId: String) {
            enrollments.remove(memberId)
        }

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
    private val properties =
        AuthProperties(
            mfa = AuthProperties.Mfa(enabled = true, encryptionKey = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })),
        )
    private val sealer = AesGcmSecretSealer(properties)
    private var hold: Long? = null
    private val methodGuard = SignInMethodGuard { hold }
    private val guard = MfaGuard(properties, members, store, sealer, store)
    private val mfa = MfaApplicationService(properties, guard, members, store, sealer, methodGuard)
    private val service = authService(oauthClient)

    private fun authService(client: OAuthClientPort) =
        AuthApplicationService(AuthDomainService(), tokens, members, client, store, store, store, guard, store, methodGuard)

    private suspend fun AuthApplicationService.signInTokens(
        email: String,
        password: String,
        linkToken: String? = null,
    ): SessionTokens = assertIs<SignInOutcome.Tokens>(signIn(email, password, linkToken)).tokens

    @Test
    fun `sign-in issues an access token with the role and a refresh token`() =
        runBlocking {
            val off = AuthProperties()
            val offGuard = MfaGuard(off, members, store, AesGcmSecretSealer(off), store)
            val offService =
                AuthApplicationService(AuthDomainService(), tokens, members, oauthClient, store, store, store, offGuard, store, methodGuard)
            val session = offService.signInTokens("admin@example.com", "long-enough-passphrase")
            assertEquals("access:admin-1:admin", session.access.token)
            assertEquals(900, session.access.expiresIn)
            assertEquals("admin-1", store.live[session.refresh.token])
        }

    @Test
    fun `unknown email and wrong password get the same 401`() {
        for ((email, password) in listOf("nobody@example.com" to "long-enough-passphrase", "kim@example.com" to "wrong")) {
            val e = assertFailsWith<DomainException> { runBlocking { service.signInTokens(email, password) } }
            assertEquals(ErrorCode.UNAUTHORIZED, e.errorCode)
        }
    }

    @Test
    fun `too many attempts lock the email even for the right password, and success resets the count`() {
        runBlocking { service.signInTokens("kim@example.com", "long-enough-passphrase") }
        repeat(3) { assertFailsWith<DomainException> { runBlocking { service.signInTokens("kim@example.com", "nope") } } }
        val e =
            assertFailsWith<TooManyRequestsException> { runBlocking { service.signInTokens("kim@example.com", "long-enough-passphrase") } }
        assertEquals(60, e.retryAfterSecs)
    }

    @Test
    fun `refresh rotates, and a spent token is rejected`() =
        runBlocking {
            val first = service.signInTokens("kim@example.com", "long-enough-passphrase").refresh.token
            val second = service.refresh(first)
            assertNotEquals(first, second.refresh.token)
            assertEquals("access:m-1:null", second.access.token)
            val e = assertFailsWith<DomainException> { service.refresh(first) }
            assertEquals(ErrorCode.UNAUTHORIZED, e.errorCode)
        }

    @Test
    fun `refresh for a withdrawn member is 401 and ends the session`() =
        runBlocking {
            val first = service.signInTokens("kim@example.com", "long-enough-passphrase").refresh.token
            members.byId.remove("m-1")
            assertFailsWith<DomainException> { service.refresh(first) }
            assertEquals(emptyMap(), store.live)
        }

    @Test
    fun `sign-out revokes the refresh token`() =
        runBlocking {
            val token = service.signInTokens("kim@example.com", "long-enough-passphrase").refresh.token
            service.signOut(token)
            assertFailsWith<DomainException> { service.refresh(token) }
            service.signOut("never-issued")
        }

    @Test
    fun `an oauth sign-in passes the language on and refuses an unknown one before the code is spent`() =
        runBlocking {
            var exchanges = 0
            val counting =
                OAuthClientPort { _, _, provider, _ ->
                    exchanges++
                    OAuthUserInfo(id = "ext-99", email = "oauth@example.com", provider = provider, name = "Kim")
                }
            val service = authService(counting)
            val model = OAuthRequestModel(code = "c", codeVerifier = "a".repeat(43), provider = OAuthProvider.GOOGLE)

            val refused = assertFailsWith<DomainException> { service.oauth(model.copy(locale = "fr")) }
            assertEquals(ErrorCode.BAD_REQUEST, refused.errorCode)
            assertEquals(0, exchanges)
            for (locale in listOf("en", null)) {
                service.oauth(model.copy(locale = locale))
                assertEquals(locale, members.oauthRequest?.locale)
            }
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
                    OAuthUserInfo(id = "g-7", email = "unverified@example.com", provider = provider, name = "Kim", picture = PHOTO)
                }
            val linking = authService(unverifiedClient)
            val model = OAuthRequestModel(code = "c", codeVerifier = "a".repeat(43), provider = OAuthProvider.GOOGLE)
            val outcome = linking.oauth(model) as OAuthOutcome.LinkRequired
            assertEquals(OAuthProvider.GOOGLE, outcome.provider)
            assertEquals(PendingLink("m-1", OAuthProvider.GOOGLE, "g-7", "unverified@example.com", PHOTO), store.pending[outcome.linkToken])

            assertFailsWith<DomainException> { linking.signInTokens("kim@example.com", "wrong", outcome.linkToken) }
            assertEquals(emptyList(), members.links, "a wrong password links nothing")

            val session = linking.signInTokens("kim@example.com", "long-enough-passphrase", outcome.linkToken)
            assertEquals(OAuthProvider.GOOGLE, session.linkedProvider)
            val linked = members.links.single().second
            assertEquals("g-7" to PHOTO, linked.providerUid to linked.providerPicture)
            assertEquals(
                null,
                linking
                    .signInTokens("kim@example.com", "long-enough-passphrase", outcome.linkToken)
                    .linkedProvider,
            )

            store.pending["other"] = PendingLink("admin-1", OAuthProvider.GITHUB, "gh-1", "a@example.com")
            assertEquals(null, linking.signInTokens("kim@example.com", "long-enough-passphrase", "other").linkedProvider)
            assertEquals(1, members.links.size, "another member's token links nothing")
        }

    @Test
    fun `linking and unlinking map their results to statuses`() =
        runBlocking {
            val model = OAuthRequestModel(code = "c", codeVerifier = "a".repeat(43), provider = OAuthProvider.GOOGLE)
            service.linkOAuth("m-1", model)
            val taken = assertFailsWith<DomainException> { service.linkOAuth("admin-1", model) }
            assertEquals(ErrorCode.CONFLICT, taken.errorCode)
            assertEquals(
                SignInMethods(password = true, emailVerified = true, providers = listOf("google"), totpAvailable = true),
                service.signInMethods("m-1"),
            )
            service.unlinkOAuth("m-1", OAuthProvider.GOOGLE)
            val last = assertFailsWith<DomainException> { service.unlinkOAuth("admin-1", OAuthProvider.GOOGLE) }
            assertEquals(ErrorCode.CONFLICT, last.errorCode)
            val gone = assertFailsWith<DomainException> { service.signInMethods("nobody") }
            assertEquals(ErrorCode.UNAUTHORIZED, gone.errorCode)
        }

    @Test
    fun `password change ends every session and resets only its own counter`() =
        runBlocking {
            val a = service.signInTokens("kim@example.com", "long-enough-passphrase").refresh.token
            service.signInTokens("kim@example.com", "long-enough-passphrase")
            assertFailsWith<DomainException> { service.signInTokens("kim@example.com", "nope") }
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
        runBlocking { service.signInTokens("kim@example.com", "long-enough-passphrase") }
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

    private fun now() = Instant.now().epochSecond

    private var recoveryCodes: List<String> = emptyList()

    /** Turns TOTP on for [memberId] through the use cases; returns the raw secret and keeps the recovery codes. */
    private suspend fun turnOn(memberId: String = "m-1"): ByteArray {
        val setup = mfa.setup(memberId)
        assertTrue(setup.otpauthUri.startsWith("otpauth://totp/Blueprint:$memberId%40example.com?secret=${setup.secret}&"))
        val secret = checkNotNull(sealer.open(memberId, StoredTotp(store.enrollments.getValue(memberId), 1)))
        assertEquals(setup.secret, Totp.base32(secret))
        recoveryCodes = mfa.activate(memberId, Totp.codeAt(secret, now()))
        assertEquals(10, recoveryCodes.size)
        val stored = members.totp.getValue(memberId)
        assertEquals(64, stored.sealed.length)
        assertEquals(1, stored.keyVersion.toInt())
        assertNull(store.enrollments[memberId])
        return secret
    }

    @Test
    fun `with TOTP on, a sign-in needs a code and a code works once`() =
        runBlocking {
            val secret = turnOn()
            assertEquals(ErrorCode.CONFLICT, assertFailsWith<DomainException> { mfa.setup("m-1") }.errorCode)
            assertTrue(service.signInMethods("m-1").totpEnabled)

            val pending = assertIs<SignInOutcome.MfaRequired>(service.signIn("kim@example.com", "long-enough-passphrase")).required
            assertEquals(300, pending.expiresIn)
            assertEquals(emptyMap(), store.live, "no session before the code")
            val wrong = assertFailsWith<DomainException> { service.verifyMfa(pending.mfaToken, "12345") }
            assertEquals(ErrorCode.UNAUTHORIZED, wrong.errorCode)

            // The activation spent the current step: the next one signs in.
            val next = Totp.codeAt(secret, now() + 30)
            val session = service.verifyMfa(pending.mfaToken, next)
            assertEquals("access:m-1:null", session.access.token)
            assertFailsWith<DomainException> { service.verifyMfa(pending.mfaToken, next) }
            val again = assertIs<SignInOutcome.MfaRequired>(service.signIn("kim@example.com", "long-enough-passphrase")).required
            assertFailsWith<DomainException> { service.verifyMfa(again.mfaToken, next) }
            assertFailsWith<DomainException>("an earlier step") { service.verifyMfa(again.mfaToken, Totp.codeAt(secret, now())) }

            // A recovery code signs in once, typed loosely.
            assertEquals(10, service.signInMethods("m-1").recoveryCodesLeft)
            service.verifyMfa(again.mfaToken, recoveryCodes[0].replace('-', ' ').lowercase())
            val third = assertIs<SignInOutcome.MfaRequired>(service.signIn("kim@example.com", "long-enough-passphrase")).required
            assertFailsWith<DomainException> { service.verifyMfa(third.mfaToken, recoveryCodes[0]) }
            assertEquals(9, service.signInMethods("m-1").recoveryCodesLeft)
        }

    @Test
    fun `a provider sign-in of a member with TOTP on also stops for the code`() =
        runBlocking {
            turnOn()
            val model = OAuthRequestModel(code = "c", codeVerifier = "a".repeat(43), provider = OAuthProvider.GOOGLE)
            assertIs<OAuthOutcome.MfaRequired>(service.oauth(model))
        }

    @Test
    fun `a link token waits for the code`() =
        runBlocking {
            val secret = turnOn()
            store.pending["lt"] = PendingLink("m-1", OAuthProvider.GOOGLE, "g-7", "kim@example.com")
            val pending = assertIs<SignInOutcome.MfaRequired>(service.signIn("kim@example.com", "long-enough-passphrase", "lt")).required
            assertEquals(emptyList(), members.links, "not before the code")
            val session = service.verifyMfa(pending.mfaToken, Totp.codeAt(secret, now() + 30))
            assertEquals(OAuthProvider.GOOGLE, session.linkedProvider)
        }

    @Test
    fun `unlinking and turning TOTP off need a fresh code`() =
        runBlocking {
            val secret = turnOn()
            for (code in listOf(null, "abc")) {
                val e = assertFailsWith<DomainException> { service.unlinkOAuth("m-1", OAuthProvider.GOOGLE, code) }
                assertEquals(ErrorCode.FORBIDDEN, e.errorCode)
            }
            service.unlinkOAuth("m-1", OAuthProvider.GOOGLE, Totp.codeAt(secret, now() + 30))

            // New recovery codes need a code too; the latest step is spent, so a recovery code it is.
            assertEquals(ErrorCode.FORBIDDEN, assertFailsWith<DomainException> { mfa.regenerateRecoveryCodes("m-1", null) }.errorCode)
            val stepUsed = Totp.codeAt(secret, now() + 30)
            assertEquals(ErrorCode.FORBIDDEN, assertFailsWith<DomainException> { mfa.regenerateRecoveryCodes("m-1", stepUsed) }.errorCode)
            val renewed = mfa.regenerateRecoveryCodes("m-1", recoveryCodes[1])
            assertEquals(10, renewed.size)
            val old = assertFailsWith<DomainException> { mfa.regenerateRecoveryCodes("m-1", recoveryCodes[2]) }
            assertEquals(ErrorCode.FORBIDDEN, old.errorCode, "old codes are gone")

            assertEquals(ErrorCode.FORBIDDEN, assertFailsWith<DomainException> { mfa.disable("m-1", null) }.errorCode)
            mfa.disable("m-1", renewed[0])
            assertNull(members.totp["m-1"])
            assertEquals(ErrorCode.CONFLICT, assertFailsWith<DomainException> { mfa.disable("m-1", null) }.errorCode)
            assertEquals(ErrorCode.CONFLICT, assertFailsWith<DomainException> { mfa.regenerateRecoveryCodes("m-1", null) }.errorCode)
            service.signInTokens("kim@example.com", "long-enough-passphrase")
            Unit
        }

    @Test
    fun `wrong codes are limited per member`() =
        runBlocking {
            val secret = turnOn()
            val pending = assertIs<SignInOutcome.MfaRequired>(service.signIn("kim@example.com", "long-enough-passphrase")).required
            val wrong = if (Totp.codeAt(secret, now()) == "999999") "999998" else "999999"
            repeat(3) { assertFailsWith<DomainException> { service.verifyMfa(pending.mfaToken, wrong) } }
            assertFailsWith<TooManyRequestsException> { service.verifyMfa(pending.mfaToken, Totp.codeAt(secret, now() + 30)) }
            Unit
        }

    @Test
    fun `right after a password reset no sign-in method is added`() =
        runBlocking {
            val setup = mfa.setup("m-1")
            val secret = checkNotNull(sealer.open("m-1", StoredTotp(store.enrollments.getValue("m-1"), 1)))
            assertEquals(setup.secret, Totp.base32(secret))
            val held =
                authService { _, _, provider, _ ->
                    hold = 61
                    OAuthUserInfo(id = "ext-99", email = "oauth@example.com", provider = provider, name = "Kim")
                }
            val model = OAuthRequestModel(code = "c", codeVerifier = "a".repeat(43), provider = OAuthProvider.GOOGLE)

            assertEquals(61, assertFailsWith<LockedException>("held during the call") { held.linkOAuth("m-1", model) }.retryAfterSecs)
            assertFailsWith<LockedException> { mfa.setup("m-1") }
            assertFailsWith<LockedException> { mfa.activate("m-1", Totp.codeAt(secret, now())) }
            assertEquals(emptyList(), members.links)
            assertNull(members.totp["m-1"])

            hold = null
            service.linkOAuth("m-1", model)
            assertEquals(1, members.links.size)
        }

    @Test
    fun `activation needs a waiting setup`() {
        val e = assertFailsWith<DomainException> { runBlocking { mfa.activate("m-1", "123456") } }
        assertEquals(ErrorCode.CONFLICT, e.errorCode)
    }

    @Test
    fun `with MFA off nothing asks for a code`() =
        runBlocking {
            members.totp["m-1"] = StoredTotp("sealed", 1)
            val off = AuthProperties()
            val offGuard = MfaGuard(off, members, store, AesGcmSecretSealer(off), store)
            val offService =
                AuthApplicationService(AuthDomainService(), tokens, members, oauthClient, store, store, store, offGuard, store, methodGuard)
            offService.signInTokens("kim@example.com", "long-enough-passphrase")
            assertEquals(SignInMethods(password = true, emailVerified = true, providers = emptyList()), offService.signInMethods("m-1"))
            val offMfa = MfaApplicationService(off, offGuard, members, store, AesGcmSecretSealer(off), methodGuard)
            assertEquals(ErrorCode.NOT_FOUND, assertFailsWith<DomainException> { offMfa.setup("m-1") }.errorCode)
            assertEquals(ErrorCode.NOT_FOUND, assertFailsWith<DomainException> { offService.verifyMfa("t", "123456") }.errorCode)
        }

    @Test
    fun `while MFA is on an admin gets the role only with TOTP on, decided again at each refresh`() =
        runBlocking {
            val session = service.signInTokens("admin@example.com", "long-enough-passphrase")
            assertEquals("access:admin-1:null", session.access.token)
            assertEquals("access:admin-1:null", service.refresh(session.refresh.token).access.token, "refresh decides again")
            assertTrue(service.signInMethods("admin-1").adminTotpRequired)
            assertEquals(false, service.signInMethods("m-1").adminTotpRequired, "not an admin")

            val secret = turnOn("admin-1")
            assertEquals(false, service.signInMethods("admin-1").adminTotpRequired)
            val pending = assertIs<SignInOutcome.MfaRequired>(service.signIn("admin@example.com", "long-enough-passphrase")).required
            val signedIn = service.verifyMfa(pending.mfaToken, Totp.codeAt(secret, now() + 30))
            assertEquals("access:admin-1:admin", signedIn.access.token)
            assertEquals("access:admin-1:admin", service.refresh(signedIn.refresh.token).access.token)
        }

    @Test
    fun `with TOTP on a password change checks the password first, then a fresh code`() =
        runBlocking {
            turnOn()
            val missing =
                assertFailsWith<DomainException> { service.changePassword("m-1", "long-enough-passphrase", "another-long-passphrase") }
            assertEquals(ErrorCode.FORBIDDEN, missing.errorCode)
            assertEquals(MfaGuard.CODE_REQUIRED_TYPE, missing.type)

            val typo =
                assertFailsWith<DomainException> { service.changePassword("m-1", "wrong", "another-long-passphrase", recoveryCodes[0]) }
            assertEquals(AuthApplicationService.WRONG_PASSWORD_TYPE, typo.type)
            assertEquals(10, service.signInMethods("m-1").recoveryCodesLeft, "a typo spends no recovery code")

            val wrong = assertFailsWith<DomainException> { service.changePassword("m-1", "long-enough-passphrase", "x", "ZZZZ-ZZZZ") }
            assertEquals(MfaGuard.CODE_WRONG_TYPE, wrong.type)
            assertEquals("long-enough-passphrase", members.passwords["m-1"])

            store.attempts.clear()
            service.changePassword("m-1", "long-enough-passphrase", "another-long-passphrase", recoveryCodes[0])
            assertEquals("another-long-passphrase", members.passwords["m-1"])
        }

    /** The mailed code is "ABCD2345"; records the calls in order. */
    private class FakeLocal : LocalSignInPort {
        val calls = mutableListOf<String>()

        override suspend fun sendCode(memberId: String) {
            calls += "send"
        }

        override suspend fun checkCode(
            memberId: String,
            code: String,
        ) {
            calls += "check"
            if (code != "ABCD2345") throw DomainException(ErrorCode.BAD_REQUEST, "the code is wrong or expired; ask for a new one")
        }

        override suspend fun hash(password: String): String = "hash:$password".also { calls += "hash" }

        override suspend fun link(
            memberId: String,
            code: String,
            hash: String,
        ) {
            calls += "link:$hash"
        }
    }

    @Test
    fun `a local link checks the mailed code, then the step-up, then the hold, and writes last`() =
        runBlocking {
            turnOn()
            val port = FakeLocal()
            val local = LocalSignInApplicationService(port, guard, methodGuard)
            val password = "a-long-enough-password"

            assertEquals(
                ErrorCode.BAD_REQUEST,
                assertFailsWith<DomainException> { local.link("m-1", "WRONG", password, recoveryCodes[0]) }.errorCode,
            )
            assertEquals(10, service.signInMethods("m-1").recoveryCodesLeft, "a wrong mail code spends no recovery code")
            val missing = assertFailsWith<DomainException> { local.link("m-1", "ABCD2345", password, null) }
            assertEquals(MfaGuard.CODE_REQUIRED_TYPE, missing.type)
            hold = 61
            assertEquals(61, assertFailsWith<LockedException> { local.link("m-1", "ABCD2345", password, recoveryCodes[0]) }.retryAfterSecs)
            assertEquals(listOf("check", "check", "check", "hash"), port.calls, "nothing written while held")

            hold = null
            port.calls.clear()
            local.link("m-1", "ABCD2345", password, recoveryCodes[1])
            assertEquals(listOf("check", "hash", "link:hash:$password"), port.calls)
            local.sendCode("m-1")
            assertEquals("send", port.calls.last())
        }
}
