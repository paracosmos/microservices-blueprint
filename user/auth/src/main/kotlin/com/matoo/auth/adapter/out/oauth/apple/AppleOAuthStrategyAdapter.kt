package com.matoo.auth.adapter.out.oauth.apple

import com.matoo.auth.adapter.out.oauth.dto.AppleIdTokenPayload
import com.matoo.auth.adapter.out.oauth.dto.AppleTokenResponse
import com.matoo.auth.adapter.out.oauth.dto.GoogleOAuthParams
import com.matoo.auth.adapter.out.oauth.dto.OAuthGrantTypes
import com.matoo.auth.application.port.out.OAuthStrategyPort
import com.matoo.auth.domain.model.OAuthUserInfo
import com.matoo.core.dto.OAuthProvider
import io.jsonwebtoken.Jwts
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
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import java.util.Base64
import java.util.Date

/**
 * Sign in with Apple (OpenID Connect authorization code flow), as in the Rust services. The client
 * secret is a short-lived ES256 JWT signed with the .p8 key. The ID token comes straight from
 * Apple's token endpoint over TLS, so its claims are checked (iss, aud, exp) without fetching
 * Apple's keys (OpenID Connect Core 3.1.3.7). An email counts only when Apple marks it verified.
 */
@RegisterReflectionForBinding(AppleTokenResponse::class, AppleIdTokenPayload::class)
@Component
class AppleOAuthStrategyAdapter(
    private val objectMapper: ObjectMapper,
    private val appleOAuthWebClient: WebClient,
    @param:Value("\${apple.oauth.enabled:false}") private val enabled: Boolean,
    @param:Value("\${apple.oauth.team-id:}") private val teamId: String,
    @param:Value("\${apple.oauth.key-id:}") private val keyId: String,
    @param:Value("\${apple.oauth.client-id:}") private val clientId: String,
    @param:Value("\${apple.oauth.private-key:}") private val privateKeyPem: String,
    @param:Value("\${apple.oauth.redirect:}") private val redirect: String,
) : OAuthStrategyPort {
    override val provider: OAuthProvider = OAuthProvider.APPLE

    // An enabled provider with a missing setting stops the service at startup, as in Rust.
    private val key: PrivateKey? =
        if (enabled) {
            val missing =
                mapOf(
                    "APP__AUTH__OAUTH__APPLE__TEAM_ID" to teamId,
                    "APP__AUTH__OAUTH__APPLE__KEY_ID" to keyId,
                    "APP__AUTH__OAUTH__APPLE__CLIENT_ID" to clientId,
                    "APP__AUTH__OAUTH__APPLE__PRIVATE_KEY_PEM" to privateKeyPem,
                    "APP__AUTH__OAUTH__APPLE__REDIRECT_URI" to redirect,
                ).filterValues { it.isBlank() }.keys
            check(missing.isEmpty()) { "Apple sign-in is enabled but not set: ${missing.joinToString()}" }
            ecKey(privateKeyPem)
        } else {
            null
        }

    override suspend fun fetchUserInfo(
        code: String,
        codeVerifier: String,
    ): OAuthUserInfo {
        val signingKey = key ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val form =
            BodyInserters
                .fromFormData(GoogleOAuthParams.GRANT_TYPE, OAuthGrantTypes.AUTHORIZATION_CODE)
                .with(GoogleOAuthParams.CODE, code)
                .with(GoogleOAuthParams.CLIENT_ID, clientId)
                .with(GoogleOAuthParams.CLIENT_SECRET, clientSecret(signingKey, Instant.now()))
                .with(GoogleOAuthParams.REDIRECT_URI, redirect)
        if (codeVerifier.isNotBlank()) form.with(GoogleOAuthParams.CODE_VERIFIER, codeVerifier)
        val tokens =
            try {
                appleOAuthWebClient
                    .post()
                    .uri("/auth/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .awaitBody<AppleTokenResponse>()
            } catch (e: WebClientResponseException) {
                if (!e.statusCode.is4xxClientError) throw e
                // Expired, reused or forged code.
                log.info("Apple rejected the authorization code: {}", e.statusCode)
                throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
            }
        return userInfo(checkedClaims(tokens.idToken, Instant.now()))
    }

    /** Apple's client secret: an ES256 JWT, valid for five minutes. */
    fun clientSecret(
        signingKey: PrivateKey,
        now: Instant,
    ): String =
        Jwts
            .builder()
            .header()
            .keyId(keyId)
            .and()
            .issuer(teamId)
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plusSeconds(CLIENT_SECRET_TTL_SECONDS)))
            .audience()
            .add(APPLE_ISSUER)
            .and()
            .subject(clientId)
            .signWith(signingKey, Jwts.SIG.ES256)
            .compact()

    /** The ID token's claims, when its issuer, audience and expiry are right. */
    fun checkedClaims(
        idToken: String,
        now: Instant,
    ): AppleIdTokenPayload {
        val payload =
            idToken.split(".").getOrNull(1)
                ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
        val claims =
            objectMapper.readValue(String(Base64.getUrlDecoder().decode(payload)), AppleIdTokenPayload::class.java)
        if (claims.iss != APPLE_ISSUER || claims.aud != clientId || claims.exp <= now.epochSecond) {
            log.warn("Apple ID token failed the iss/aud/exp check (iss={})", claims.iss)
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
        }
        return claims
    }

    private fun userInfo(claims: AppleIdTokenPayload): OAuthUserInfo {
        // An unverified email is not trusted to identify anyone; the account needs one.
        val email =
            claims.email?.takeIf { claims.emailVerified == "true" }
                ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Apple did not share a verified email")
        return OAuthUserInfo(id = claims.sub, email = email, provider = OAuthProvider.APPLE)
    }

    private companion object {
        const val APPLE_ISSUER = "https://appleid.apple.com"
        const val CLIENT_SECRET_TTL_SECONDS = 300L
        val log = LoggerFactory.getLogger(AppleOAuthStrategyAdapter::class.java)

        fun ecKey(pem: String): PrivateKey {
            val body =
                pem
                    .replace("\\n", "\n")
                    .lines()
                    .filterNot { it.startsWith("-----") }
                    .joinToString("")
                    .replace("\\s".toRegex(), "")
            return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(body)))
        }
    }
}
