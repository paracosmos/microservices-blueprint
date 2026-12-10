package com.matoo.auth.adapter.out.oauth.google

import com.matoo.auth.adapter.out.oauth.dto.GoogleIdTokenPayload
import com.matoo.auth.adapter.out.oauth.dto.GoogleOAuthParams
import com.matoo.auth.adapter.out.oauth.dto.GoogleTokenResponse
import com.matoo.auth.adapter.out.oauth.dto.OAuthGrantTypes
import com.matoo.auth.application.port.out.OAuthStrategyPort
import com.matoo.auth.domain.model.OAuthUserInfo
import com.matoo.core.dto.OAuthProvider
import org.slf4j.LoggerFactory
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.BodyInserters
import org.springframework.web.reactive.function.client.WebClient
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
    @param:Value("\${google.oauth.redirect}")
    private val redirect: String,
) : OAuthStrategyPort {
    override val provider: OAuthProvider = OAuthProvider.GOOGLE

    override suspend fun fetchUserInfo(
        code: String,
        codeVerifier: String,
    ): OAuthUserInfo {
        // Off (APP__AUTH__OAUTH__GOOGLE__ENABLED=false): 404, as in the Rust services.
        if (!enabled) throw ResponseStatusException(HttpStatus.NOT_FOUND)
        // Token request to Google (code + verifier + secret)
        val responseBody =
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
                .awaitBody<GoogleTokenResponse>() // .awaitBody<String>()
        return decodeIdToken(responseBody.idToken)
    }

    private fun decodeIdToken(idToken: String): OAuthUserInfo {
        return runCatching {
            // JWT [header].[payload].[signature]
            val payloadBase64 =
                idToken.split(".").getOrNull(1)
                    ?: throw IllegalArgumentException("Malformed ID token: missing payload segment")
            // Base64Url(JWT)
            val decodedPayload = String(Base64.getUrlDecoder().decode(payloadBase64))
            objectMapper.readValue(decodedPayload, GoogleIdTokenPayload::class.java)
        }.map { payload ->
            OAuthUserInfo(
                id = payload.sub,
                email = payload.email,
                name = payload.name,
                picture = payload.picture,
                provider = OAuthProvider.GOOGLE,
            )
        }.getOrThrow() // on failure, defer to the upstream error handler
    }
}
