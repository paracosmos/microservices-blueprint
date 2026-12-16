package com.matoo.auth.adapter.out.oauth.google

import com.matoo.auth.adapter.out.oauth.RedirectUris
import com.matoo.auth.adapter.out.oauth.dto.GoogleIdTokenPayload
import com.matoo.auth.adapter.out.oauth.dto.GoogleOAuthParams
import com.matoo.auth.adapter.out.oauth.dto.GoogleTokenResponse
import com.matoo.auth.adapter.out.oauth.dto.OAuthGrantTypes
import com.matoo.auth.application.port.out.OAuthStrategyPort
import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.auth.domain.model.OAuthUserInfo
import org.slf4j.LoggerFactory
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.BodyInserters
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.springframework.web.reactive.function.client.awaitBody
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.ObjectMapper
import java.util.Base64

@RegisterReflectionForBinding(GoogleTokenResponse::class, GoogleIdTokenPayload::class)
@Component
class GoogleOAuthStrategyAdapter(
    private val objectMapper: ObjectMapper,
    private val googleOAuthWebClient: WebClient,
    @param:Value("\${google.oauth.enabled:false}")
    private val enabled: Boolean,
    @param:Value("\${google.oauth.client-id}")
    private val clientId: String,
    @param:Value("\${google.oauth.client-secret}")
    private val clientSecret: String,
    @Value("\${google.oauth.redirect}")
    redirect: String,
) : OAuthStrategyPort {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override val provider: OAuthProvider = OAuthProvider.GOOGLE

    private val redirects = RedirectUris(redirect)

    override suspend fun fetchUserInfo(
        code: String,
        codeVerifier: String,
        redirectUri: String?,
    ): OAuthUserInfo {
        // Off (APP__AUTH__OAUTH__GOOGLE__ENABLED=false): 404, as in the Rust services.
        if (!enabled) throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val redirect = redirects.resolve(redirectUri)
        // Token request to Google (code + verifier + secret)
        // A rejected code (expired, reused, wrong verifier) is the caller's problem: 401, as in Rust.
        val responseBody =
            try {
                googleOAuthWebClient
                    .post()
                    .uri("/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(
                        BodyInserters
                            .fromFormData(GoogleOAuthParams.CODE, code)
                            .with(GoogleOAuthParams.CLIENT_ID, clientId)
                            .with(GoogleOAuthParams.CLIENT_SECRET, clientSecret)
                            .with(GoogleOAuthParams.CODE_VERIFIER, codeVerifier) // FE verifier
                            .with(GoogleOAuthParams.GRANT_TYPE, OAuthGrantTypes.AUTHORIZATION_CODE)
                            .with(GoogleOAuthParams.REDIRECT_URI, redirect), // FE redirect_uri identical
                    ).retrieve()
                    .awaitBody<GoogleTokenResponse>()
            } catch (e: WebClientResponseException) {
                if (!e.statusCode.is4xxClientError) throw e
                // The RFC 6749 section 5.2 error code tells why (invalid_grant: expired or reused code,
                // or a redirect_uri or verifier unlike the authorization request's); error_description is
                // free text and stays out of the log.
                val error = runCatching { e.getResponseBodyAs(OAuthErrorBody::class.java)?.error }.getOrNull()
                logger.info(
                    "Google rejected the authorization code: {} {} (redirect_uri {})",
                    e.statusCode,
                    error,
                    redirect,
                )
                throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
            }
        return decodeIdToken(responseBody.idToken)
    }

    private fun decodeIdToken(idToken: String): OAuthUserInfo {
        // The ID token comes straight from Google's token endpoint over TLS, so its signature
        // need not be checked again (OpenID Connect Core 3.1.3.7).
        val payload =
            runCatching {
                val payloadBase64 =
                    idToken.split(".").getOrNull(1)
                        ?: throw IllegalArgumentException("Malformed ID token: missing payload segment")
                objectMapper.readValue(String(Base64.getUrlDecoder().decode(payloadBase64)), GoogleIdTokenPayload::class.java)
            }.getOrThrow()
        // An unverified email must not reach an account that holds that email (account takeover).
        if (payload.emailVerified != true) {
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google did not share a verified email")
        }
        return OAuthUserInfo(
            id = payload.sub,
            email = payload.email,
            name = payload.name,
            picture = payload.picture,
            provider = OAuthProvider.GOOGLE,
        )
    }
}

/** The error answer of a token endpoint (RFC 6749 section 5.2), its code only. */
private data class OAuthErrorBody(
    val error: String? = null,
)
