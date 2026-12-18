package com.matoo.auth.adapter.`in`.web

import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.port.`in`.AuthUseCase
import com.matoo.auth.application.port.`in`.LocalSignInUseCase
import com.matoo.auth.application.port.`in`.MfaUseCase
import com.matoo.auth.application.port.`in`.TotpSetup
import com.matoo.auth.application.port.out.SignInMethods
import com.matoo.auth.application.service.AuthApplicationService
import com.matoo.auth.application.service.MfaGuard
import com.matoo.auth.domain.model.IssuedToken
import com.matoo.auth.domain.model.MfaPending
import com.matoo.auth.domain.model.OAuthOutcome
import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.auth.domain.model.SessionTokens
import com.matoo.auth.domain.model.SignInOutcome
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.core.support.exception.GlobalExceptionHandler
import com.matoo.core.support.exception.LockedException
import com.matoo.core.support.exception.TooManyRequestsException
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import kotlin.test.assertEquals

class AuthControllerTest {
    private class FakeAuth : AuthUseCase {
        var oauth: OAuthRequestModel? = null

        private val tokens = SessionTokens(IssuedToken("access", 900), IssuedToken("refresh", 1_209_600))

        override suspend fun signIn(
            email: String,
            password: String,
            linkToken: String?,
        ): SignInOutcome =
            when (email) {
                "locked@example.com" -> throw TooManyRequestsException(42, "too many failed sign-ins")
                "kim@example.com" -> SignInOutcome.Tokens(tokens.copy(linkedProvider = OAuthProvider.GOOGLE.takeIf { linkToken == "lt-1" }))
                "totp@example.com" -> SignInOutcome.MfaRequired(MfaPending("mfa-1", 300))
                else -> throw DomainException(ErrorCode.UNAUTHORIZED)
            }

        override suspend fun verifyMfa(
            mfaToken: String,
            code: String,
        ): SessionTokens = if (mfaToken == "mfa-1" && code == "123456") tokens else throw DomainException(ErrorCode.UNAUTHORIZED)

        override suspend fun refresh(refreshToken: String): SessionTokens =
            if (refreshToken == "upstream") {
                throw WebClientResponseException.create(
                    401,
                    "Unauthorized",
                    HttpHeaders.EMPTY,
                    "{\"error\":\"secret detail\"}".toByteArray(),
                    null,
                )
            } else {
                tokens
            }

        override suspend fun signOut(refreshToken: String) {}

        override suspend fun oauth(model: OAuthRequestModel): OAuthOutcome {
            oauth = model
            return if (model.code == "held") OAuthOutcome.LinkRequired(model.provider, "lt-1") else OAuthOutcome.Tokens(tokens)
        }

        var linked: Pair<String, OAuthProvider>? = null

        override suspend fun linkOAuth(
            memberId: String,
            model: OAuthRequestModel,
        ) {
            linked = memberId to model.provider
        }

        override suspend fun signInMethods(memberId: String): SignInMethods =
            SignInMethods(password = true, emailVerified = true, providers = listOf("github"), adminTotpRequired = memberId == "root")

        var unlinkCode: String? = null

        override suspend fun unlinkOAuth(
            memberId: String,
            provider: OAuthProvider,
            code: String?,
        ) {
            unlinkCode = code
            if (provider == OAuthProvider.GITHUB) throw DomainException(ErrorCode.CONFLICT, "the last sign-in method cannot be removed")
        }

        var changed: Triple<String, String, String>? = null
        var changeCode: String? = null

        override suspend fun changePassword(
            memberId: String,
            current: String,
            new: String,
            code: String?,
        ) {
            if (current == "wrong") {
                throw DomainException(
                    ErrorCode.FORBIDDEN,
                    "the current password is wrong",
                    type = AuthApplicationService.WRONG_PASSWORD_TYPE,
                )
            }
            if (current == "totp-on" && code == null) {
                throw DomainException(ErrorCode.FORBIDDEN, MfaGuard.CODE_REQUIRED, type = MfaGuard.CODE_REQUIRED_TYPE)
            }
            if (current == "totp-on" && code != "123456") throw MfaGuard.wrongCode(ErrorCode.FORBIDDEN)
            changed = Triple(memberId, current, new)
            changeCode = code
        }
    }

    private class FakeMfa : MfaUseCase {
        val calls = mutableListOf<String>()

        override suspend fun setup(memberId: String): TotpSetup {
            if (memberId == "m-reset") throw LockedException(61, "sign-in methods cannot be added right after a password reset")
            return TotpSetup("JBSWY3DPEHPK3PXP", "otpauth://totp/x", 600)
        }

        override suspend fun activate(
            memberId: String,
            code: String,
        ): List<String> {
            calls += "activate:$memberId:$code"
            return listOf("AAAA-BBBB-CCCC-DDDD-EEEE-FFFF")
        }

        override suspend fun disable(
            memberId: String,
            code: String?,
        ) {
            if (code == null) throw DomainException(ErrorCode.FORBIDDEN, "this change needs a one-time code in X-MFA-Code")
            calls += "disable:$memberId:$code"
        }

        override suspend fun regenerateRecoveryCodes(
            memberId: String,
            code: String?,
        ): List<String> {
            if (code == null) throw DomainException(ErrorCode.FORBIDDEN, "this change needs a one-time code in X-MFA-Code")
            calls += "renew:$memberId:$code"
            return listOf("1111-2222-3333-4444-5555-6666")
        }
    }

    /** The mailed code is "ABCD2345"; m-kim has a password already. */
    private class FakeLocal : LocalSignInUseCase {
        val linked = mutableListOf<List<String?>>()
        var sent = 0

        override suspend fun sendCode(memberId: String) {
            if (memberId == "m-kim") throw DomainException(ErrorCode.CONFLICT, "email and password sign-in is already linked")
            if (sent++ > 0) throw TooManyRequestsException(60, "a code was sent a moment ago; wait before asking again")
        }

        override suspend fun link(
            memberId: String,
            code: String,
            password: String,
            mfaCode: String?,
        ) {
            if (code != "ABCD2345") throw DomainException(ErrorCode.BAD_REQUEST, "the code is wrong or expired; ask for a new one")
            if (memberId == "m-kim") throw DomainException(ErrorCode.CONFLICT, "email and password sign-in is already linked")
            if (memberId == "m-reset") throw LockedException(61, "sign-in methods cannot be added right after a password reset")
            if (memberId == "m-totp" && mfaCode == null) {
                throw DomainException(ErrorCode.FORBIDDEN, MfaGuard.CODE_REQUIRED, type = MfaGuard.CODE_REQUIRED_TYPE)
            }
            linked += listOf(memberId, code, password, mfaCode)
        }
    }

    private val auth = FakeAuth()
    private val mfa = FakeMfa()
    private val local = FakeLocal()
    private val client =
        WebTestClient
            .bindToController(AuthController(auth), MfaController(auth, mfa), LocalSignInController(local))
            .controllerAdvice(GlobalExceptionHandler())
            .build()

    @Test
    fun `a new sign-in method right after a password reset is 423 with the time to wait`() {
        client
            .post()
            .uri("/api/v1/auth/mfa/totp/setup")
            .header("x-user-id", "m-reset")
            .exchange()
            .expectStatus()
            .isEqualTo(423)
            .expectHeader()
            .valueEquals(HttpHeaders.RETRY_AFTER, "61")
            .expectBody()
            .jsonPath("$.detail")
            .isEqualTo("sign-in methods cannot be added right after a password reset")
    }

    private fun post(
        path: String,
        body: String,
    ) = client
        .post()
        .uri(path)
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(body)
        .exchange()

    @Test
    fun `sign-in answers the shared token shape and is never cached`() {
        post("/api/v1/auth/signin", """{"email":"kim@example.com","password":"long-enough-passphrase"}""")
            .expectStatus()
            .isOk
            .expectHeader()
            .valueEquals("Cache-Control", "no-store")
            .expectHeader()
            .valueEquals("Pragma", "no-cache")
            .expectBody()
            .jsonPath("$.accessToken")
            .isEqualTo("access")
            .jsonPath("$.tokenType")
            .isEqualTo("Bearer")
            .jsonPath("$.expiresIn")
            .isEqualTo(900)
            .jsonPath("$.refreshToken")
            .isEqualTo("refresh")
            .jsonPath("$.refreshExpiresIn")
            .isEqualTo(1_209_600)
    }

    @Test
    fun `wrong credentials are 401, a locked email is 429 with Retry-After, a blank body is 400`() {
        post("/api/v1/auth/signin", """{"email":"x@example.com","password":"nope"}""").expectStatus().isUnauthorized
        post("/api/v1/auth/signin", """{"email":"locked@example.com","password":"nope"}""")
            .expectStatus()
            .isEqualTo(429)
            .expectHeader()
            .valueEquals("Retry-After", "42")
        post("/api/v1/auth/signin", """{"email":"","password":""}""").expectStatus().isBadRequest
    }

    @Test
    fun `refresh, sign-out and an upstream failure`() {
        post("/api/v1/auth/refresh", """{"refreshToken":"r"}""").expectStatus().isOk
        post("/api/v1/auth/signout", """{"refreshToken":"r"}""").expectStatus().isNoContent
        post("/api/v1/auth/refresh", """{"refreshToken":"upstream"}""")
            .expectStatus()
            .isEqualTo(502)
            .expectBody()
            .jsonPath("$.error")
            .doesNotExist()
    }

    @Test
    fun `oauth picks the provider from the path and 404s an unknown one`() {
        post("/api/v1/auth/oauth/github", """{"code":"c","codeVerifier":"v"}""").expectStatus().isOk
        assertEquals("GITHUB", auth.oauth?.provider?.name)
        post("/api/v1/auth/oauth/apple", """{"code":"c","codeVerifier":"v"}""").expectStatus().isNotFound
    }

    @Test
    fun `an account to sign in to first gets a problem with the link token`() {
        post("/api/v1/auth/oauth/google", """{"code":"held","codeVerifier":"v"}""")
            .expectStatus()
            .isEqualTo(409)
            .expectHeader()
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.status")
            .isEqualTo(409)
            .jsonPath("$.provider")
            .isEqualTo("google")
            .jsonPath("$.linkToken")
            .isEqualTo("lt-1")
            .jsonPath("$.accessToken")
            .doesNotExist()

        post("/api/v1/auth/signin", """{"email":"kim@example.com","password":"p","linkToken":"lt-1"}""")
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.linkedProvider")
            .isEqualTo("google")
        post("/api/v1/auth/signin", """{"email":"kim@example.com","password":"p"}""")
            .expectBody()
            .jsonPath("$.linkedProvider")
            .doesNotExist()
    }

    @Test
    fun `members link, list and unlink providers`() {
        fun asMember(
            method: org.springframework.http.HttpMethod,
            path: String,
        ) = client
            .method(method)
            .uri(path)
            .header("X-User-Id", "m-1")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"code":"c","codeVerifier":"v"}""")
            .exchange()
        asMember(org.springframework.http.HttpMethod.POST, "/api/v1/auth/oauth/google/link").expectStatus().isNoContent
        assertEquals("m-1" to OAuthProvider.GOOGLE, auth.linked)
        post("/api/v1/auth/oauth/google/link", """{"code":"c","codeVerifier":"v"}""").expectStatus().isUnauthorized

        client
            .get()
            .uri("/api/v1/auth/identities")
            .header("X-User-Id", "m-1")
            .exchange()
            .expectStatus()
            .isOk
            .expectBody()
            .jsonPath("$.password")
            .isEqualTo(true)
            .jsonPath("$.emailVerified")
            .isEqualTo(true)
            .jsonPath("$.providers[0]")
            .isEqualTo("github")
            .jsonPath("$.adminTotpRequired")
            .isEqualTo(false)
        client
            .get()
            .uri("/api/v1/auth/identities")
            .header("X-User-Id", "root")
            .exchange()
            .expectBody()
            .jsonPath("$.adminTotpRequired")
            .isEqualTo(true)

        fun unlink(provider: String) =
            client
                .delete()
                .uri("/api/v1/auth/identities/$provider")
                .header("X-User-Id", "m-1")
                .exchange()
        unlink("google").expectStatus().isNoContent
        client
            .delete()
            .uri("/api/v1/auth/identities/google")
            .header("X-User-Id", "m-1")
            .header("X-MFA-Code", "654321")
            .exchange()
            .expectStatus()
            .isNoContent
        assertEquals("654321", auth.unlinkCode)
        unlink("github").expectStatus().isEqualTo(409)
        unlink("kakao").expectStatus().isNotFound
    }

    @Test
    fun `password change needs the edge member header and checks the new length`() {
        fun change(body: String) =
            client
                .post()
                .uri("/api/v1/auth/password")
                .header("X-User-Id", "m-1")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
        change("""{"currentPassword":"old-passphrase","newPassword":"another-long-passphrase"}""").expectStatus().isNoContent
        assertEquals(Triple("m-1", "old-passphrase", "another-long-passphrase"), auth.changed)
        change("""{"currentPassword":"wrong","newPassword":"another-long-passphrase"}""")
            .expectStatus()
            .isForbidden
            .expectBody()
            .jsonPath("$.type")
            .isEqualTo(AuthApplicationService.WRONG_PASSWORD_TYPE)
        change("""{"currentPassword":"old-passphrase","newPassword":"short"}""").expectStatus().isBadRequest
        post("/api/v1/auth/password", """{"currentPassword":"a","newPassword":"another-long-passphrase"}""").expectStatus().isUnauthorized
    }

    @Test
    fun `a member with TOTP on gets an mfa token, then tokens for the code`() {
        post("/api/v1/auth/signin", """{"email":"totp@example.com","password":"p"}""")
            .expectStatus()
            .isForbidden
            .expectHeader()
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.mfaToken")
            .isEqualTo("mfa-1")
            .jsonPath("$.expiresIn")
            .isEqualTo(300)
            .jsonPath("$.accessToken")
            .doesNotExist()
        post("/api/v1/auth/mfa/verify", """{"mfaToken":"mfa-1","code":"000000"}""").expectStatus().isUnauthorized
        post("/api/v1/auth/mfa/verify", """{"mfaToken":"mfa-1","code":"123456"}""")
            .expectStatus()
            .isOk
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.accessToken")
            .isEqualTo("access")
    }

    @Test
    fun `setup, activation and removal take the member from the edge header`() {
        client
            .post()
            .uri("/api/v1/auth/mfa/totp/setup")
            .header("X-User-Id", "m-1")
            .exchange()
            .expectStatus()
            .isOk
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.secret")
            .isEqualTo("JBSWY3DPEHPK3PXP")
            .jsonPath("$.otpauthUri")
            .isEqualTo("otpauth://totp/x")
        client
            .post()
            .uri("/api/v1/auth/mfa/totp/activate")
            .header("X-User-Id", "m-1")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"code":"123456"}""")
            .exchange()
            .expectStatus()
            .isOk
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.recoveryCodes[0]")
            .isEqualTo("AAAA-BBBB-CCCC-DDDD-EEEE-FFFF")
        client
            .delete()
            .uri("/api/v1/auth/mfa/totp")
            .header("X-User-Id", "m-1")
            .exchange()
            .expectStatus()
            .isForbidden
        client
            .delete()
            .uri("/api/v1/auth/mfa/totp")
            .header("X-User-Id", "m-1")
            .header("X-MFA-Code", "222222")
            .exchange()
            .expectStatus()
            .isNoContent
        assertEquals(listOf("activate:m-1:123456", "disable:m-1:222222"), mfa.calls)
        post("/api/v1/auth/mfa/totp/activate", """{"code":"123456"}""").expectStatus().isUnauthorized
    }

    @Test
    fun `new recovery codes need a code and are not cached`() {
        client
            .post()
            .uri("/api/v1/auth/mfa/recovery-codes")
            .header("X-User-Id", "m-1")
            .exchange()
            .expectStatus()
            .isForbidden
        client
            .post()
            .uri("/api/v1/auth/mfa/recovery-codes")
            .header("X-User-Id", "m-1")
            .header("X-MFA-Code", "333333")
            .exchange()
            .expectStatus()
            .isOk
            .expectHeader()
            .valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.recoveryCodes[0]")
            .isEqualTo("1111-2222-3333-4444-5555-6666")
        assertEquals(listOf("renew:m-1:333333"), mfa.calls)
    }

    @Test
    fun `password change sends the step-up code and tells the 403s apart by type`() {
        fun change(code: String?) =
            client
                .post()
                .uri("/api/v1/auth/password")
                .header("X-User-Id", "m-1")
                .apply { if (code != null) header("X-MFA-Code", code) }
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""{"currentPassword":"totp-on","newPassword":"another-long-passphrase"}""")
                .exchange()
        change(null)
            .expectStatus()
            .isForbidden
            .expectBody()
            .jsonPath("$.type")
            .isEqualTo(MfaGuard.CODE_REQUIRED_TYPE)
        change("000000")
            .expectStatus()
            .isForbidden
            .expectBody()
            .jsonPath("$.type")
            .isEqualTo(MfaGuard.CODE_WRONG_TYPE)
        change("123456").expectStatus().isNoContent
        assertEquals("123456", auth.changeCode)
    }

    @Test
    fun `a member links an email and password sign-in with the mailed code`() {
        fun sendCode(member: String?) =
            client
                .post()
                .uri("/api/v1/auth/identities/local/code")
                .apply { if (member != null) header("X-User-Id", member) }
                .exchange()
        sendCode("m-1").expectStatus().isAccepted
        sendCode("m-1")
            .expectStatus()
            .isEqualTo(429)
            .expectHeader()
            .valueEquals(HttpHeaders.RETRY_AFTER, "60")
        sendCode("m-kim").expectStatus().isEqualTo(409)
        sendCode(null).expectStatus().isUnauthorized

        fun link(
            member: String?,
            code: String,
            password: String,
            mfaCode: String? = null,
        ) = client
            .post()
            .uri("/api/v1/auth/identities/local")
            .apply { if (member != null) header("X-User-Id", member) }
            .apply { if (mfaCode != null) header("X-MFA-Code", mfaCode) }
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"code":"$code","password":"$password"}""")
            .exchange()
        val good = "a-long-enough-password"
        link("m-1", "ABCD2345", "short").expectStatus().isBadRequest
        assertEquals(emptyList(), local.linked, "the policy is checked first")
        link("m-1", "WRONG", good).expectStatus().isBadRequest
        link("m-kim", "ABCD2345", good).expectStatus().isEqualTo(409)
        link("m-reset", "ABCD2345", good)
            .expectStatus()
            .isEqualTo(423)
            .expectHeader()
            .valueEquals(HttpHeaders.RETRY_AFTER, "61")
        link("m-totp", "ABCD2345", good)
            .expectStatus()
            .isForbidden
            .expectBody()
            .jsonPath("$.type")
            .isEqualTo(MfaGuard.CODE_REQUIRED_TYPE)
        link(null, "ABCD2345", good).expectStatus().isUnauthorized
        link("m-1", "ABCD2345", good).expectStatus().isNoContent
        link("m-totp", "ABCD2345", good, "123456").expectStatus().isNoContent
        assertEquals(listOf(listOf("m-1", "ABCD2345", good, null), listOf("m-totp", "ABCD2345", good, "123456")), local.linked)
    }
}
