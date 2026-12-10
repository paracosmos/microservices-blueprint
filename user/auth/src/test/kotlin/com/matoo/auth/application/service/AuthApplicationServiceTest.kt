package com.matoo.auth.application.service

import com.matoo.auth.application.model.AuthRequestModel
import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.port.out.OAuthClientPort
import com.matoo.auth.application.port.out.TokenProviderPort
import com.matoo.auth.application.port.out.UserClientPort
import com.matoo.auth.domain.model.OAuthUserInfo
import com.matoo.auth.domain.model.TokenPair
import com.matoo.auth.domain.service.AuthDomainService
import com.matoo.core.dto.OAuthProvider
import com.matoo.core.dto.user.LocalSigninRequest
import com.matoo.core.dto.user.OAuthSigninRequest
import com.matoo.core.dto.user.SigninResponse
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * An application service unit test with fake ports (no external infrastructure).
 * Checks the local sign-in / OAuth token orchestration: arguments passed to the lower ports,
 * the claims, the token subject, the returned TokenPair, and propagation of port failures.
 */
class AuthApplicationServiceTest {
    private class FakeUserClientPort(
        private val response: SigninResponse = SigninResponse("user-1", "res@example.com"),
        private val failLocal: Boolean = false,
    ) : UserClientPort {
        var localRequest: LocalSigninRequest? = null
        var oauthRequest: OAuthSigninRequest? = null

        override suspend fun signinLocal(body: LocalSigninRequest): SigninResponse {
            localRequest = body
            if (failLocal) error("downstream user service down")
            return response
        }

        override suspend fun signinOAuth(body: OAuthSigninRequest): SigninResponse {
            oauthRequest = body
            return response
        }
    }

    private class FakeOAuthClientPort(
        val info: OAuthUserInfo =
            OAuthUserInfo(
                id = "ext-99",
                email = "oauth@example.com",
                provider = OAuthProvider.GOOGLE,
                name = "kim",
                picture = "http://pic",
            ),
    ) : OAuthClientPort {
        override suspend fun getExternalUserInfo(
            code: String,
            codeVerifier: String,
            provider: OAuthProvider,
        ): OAuthUserInfo = info
    }

    private class FakeTokenProviderPort(
        private val pair: TokenPair = TokenPair("access-tok", "refresh-tok"),
    ) : TokenProviderPort {
        var subject: String? = null
        var claims: Map<String, Any>? = null

        override fun generate(
            userId: String,
            claims: Map<String, Any>?,
        ): TokenPair {
            this.subject = userId
            this.claims = claims
            return pair
        }
    }

    private fun service(
        user: FakeUserClientPort,
        oauth: FakeOAuthClientPort = FakeOAuthClientPort(),
        token: FakeTokenProviderPort = FakeTokenProviderPort(),
    ) = AuthApplicationService(AuthDomainService(), token, user, oauth)

    @Test
    fun `auth signs in locally and issues token with email claim`() {
        val user = FakeUserClientPort(SigninResponse("user-1", "res@example.com"))
        val token = FakeTokenProviderPort()

        val result =
            runBlocking {
                service(user, token = token).auth(AuthRequestModel(email = "login@example.com", password = "secret12!"))
            }

        // Passed to signinLocal wrapped in EmailType/PasswordType
        assertEquals("login@example.com", user.localRequest?.email?.value)
        assertEquals("secret12!", user.localRequest?.password?.value)
        // Token subject = SigninResponse.userId, claims include email
        assertEquals("user-1", token.subject)
        assertEquals("login@example.com", token.claims?.get("email"))
        // TokenPair mapping
        assertEquals("access-tok", result.accessToken)
        assertEquals("refresh-tok", result.refreshToken)
    }

    @Test
    fun `oauth fetches external info then signs in and issues token with email and provider claims`() {
        val user = FakeUserClientPort(SigninResponse("user-1", "res@example.com"))
        val oauth = FakeOAuthClientPort()
        val token = FakeTokenProviderPort()

        val result =
            runBlocking {
                service(user, oauth, token).oauth(
                    OAuthRequestModel(code = "auth-code", codeVerifier = "verifier", provider = OAuthProvider.GOOGLE),
                )
            }

        // External user info -> signinOAuth request mapping
        assertEquals(oauth.info.email, user.oauthRequest?.email?.value)
        assertEquals(OAuthProvider.GOOGLE, user.oauthRequest?.oauthProvider)
        assertEquals(oauth.info.id, user.oauthRequest?.providerUid)
        // subject = SigninResponse.userId, claims = {email, provider}
        assertEquals("user-1", token.subject)
        assertEquals(oauth.info.email, token.claims?.get("email"))
        assertEquals(OAuthProvider.GOOGLE.name, token.claims?.get("provider"))
        assertEquals("access-tok", result.accessToken)
        assertEquals("refresh-tok", result.refreshToken)
    }

    @Test
    fun `auth propagates downstream port failure`() {
        val user = FakeUserClientPort(failLocal = true)

        assertFailsWith<IllegalStateException> {
            runBlocking {
                service(user).auth(AuthRequestModel(email = "login@example.com", password = "secret12!"))
            }
        }
    }
}
