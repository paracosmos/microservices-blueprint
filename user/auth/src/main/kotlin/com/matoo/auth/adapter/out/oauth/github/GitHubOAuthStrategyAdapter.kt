package com.matoo.auth.adapter.out.oauth.github

import com.matoo.auth.adapter.out.oauth.RedirectUris
import com.matoo.auth.adapter.out.oauth.dto.GitHubEmail
import com.matoo.auth.adapter.out.oauth.dto.GitHubTokenResponse
import com.matoo.auth.adapter.out.oauth.dto.GitHubUser
import com.matoo.auth.adapter.out.oauth.dto.GoogleOAuthParams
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

/**
 * Sign-in with a GitHub OAuth app, as in the Rust services. GitHub issues no ID token to OAuth
 * apps, so the access token reads the numeric account id (`GET /user`) and the primary verified
 * email (`GET /user/emails`, scope `user:email`); the token is not kept.
 */
@RegisterReflectionForBinding(GitHubTokenResponse::class, GitHubUser::class, GitHubEmail::class)
@Component
class GitHubOAuthStrategyAdapter(
    private val githubOAuthWebClient: WebClient,
    private val githubApiWebClient: WebClient,
    @param:Value("\${github.oauth.enabled:false}") private val enabled: Boolean,
    @param:Value("\${github.oauth.client-id:}") private val clientId: String,
    @param:Value("\${github.oauth.client-secret:}") private val clientSecret: String,
    @Value("\${github.oauth.redirect:}") redirect: String,
) : OAuthStrategyPort {
    override val provider: OAuthProvider = OAuthProvider.GITHUB

    private val redirects = RedirectUris(redirect)

    init {
        // An enabled provider with a missing setting stops the service at startup, as in Rust.
        if (enabled) {
            val missing =
                mapOf(
                    "APP__AUTH__OAUTH__GITHUB__CLIENT_ID" to clientId,
                    "APP__AUTH__OAUTH__GITHUB__CLIENT_SECRET" to clientSecret,
                    "APP__AUTH__OAUTH__GITHUB__REDIRECT_URI" to redirects.toString(),
                ).filterValues { it.isBlank() }.keys
            check(missing.isEmpty()) { "GitHub sign-in is enabled but not set: ${missing.joinToString()}" }
        }
    }

    override suspend fun fetchUserInfo(
        code: String,
        codeVerifier: String,
        redirectUri: String?,
    ): OAuthUserInfo {
        if (!enabled) throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val token = accessToken(code, codeVerifier, redirects.resolve(redirectUri))
        val user = get<GitHubUser>("/user", token)
        val emails = get<List<GitHubEmail>>("/user/emails", token)
        // Only the primary address, and only once GitHub has verified it; the account needs one.
        val email =
            emails.firstOrNull { it.primary && it.verified }?.email
                ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "GitHub did not share a verified email")
        return OAuthUserInfo(
            // The numeric id: a login can be renamed and then taken by someone else.
            id = user.id.toString(),
            email = email,
            name = user.name?.takeIf { it.isNotBlank() } ?: user.login,
            picture = user.avatarUrl,
            provider = OAuthProvider.GITHUB,
        )
    }

    /** Exchanges the code; GitHub may refuse it with status 200 and an `error` field. */
    private suspend fun accessToken(
        code: String,
        codeVerifier: String,
        redirect: String,
    ): String {
        val response =
            try {
                githubOAuthWebClient
                    .post()
                    .uri("/login/oauth/access_token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(
                        BodyInserters
                            .fromFormData(GoogleOAuthParams.GRANT_TYPE, OAuthGrantTypes.AUTHORIZATION_CODE)
                            .with(GoogleOAuthParams.CODE, code)
                            .with(GoogleOAuthParams.CLIENT_ID, clientId)
                            .with(GoogleOAuthParams.CLIENT_SECRET, clientSecret)
                            .with(GoogleOAuthParams.REDIRECT_URI, redirect)
                            .with(GoogleOAuthParams.CODE_VERIFIER, codeVerifier),
                    ).retrieve()
                    .awaitBody<GitHubTokenResponse>()
            } catch (e: WebClientResponseException) {
                if (!e.statusCode.is4xxClientError) throw e
                codeRejected(e.statusCode)
            }
        if (response.error != null || response.accessToken.isNullOrBlank()) codeRejected(response.error)
        return response.accessToken
    }

    /** `GET <api><path>` with the member's access token; 401 when GitHub refuses the token. */
    private suspend inline fun <reified T : Any> get(
        path: String,
        token: String,
    ): T =
        try {
            githubApiWebClient
                .get()
                .uri(path)
                .headers { it.setBearerAuth(token) }
                .retrieve()
                .awaitBody<T>()
        } catch (e: WebClientResponseException) {
            if (e.statusCode != HttpStatus.UNAUTHORIZED) throw e
            log.info("GitHub refused the access token on {}", path)
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
        }

    /** An expired, reused or forged code, or a wrong verifier: the caller's problem, 401 as in Rust. */
    private fun codeRejected(reason: Any?): Nothing {
        log.info("GitHub rejected the authorization code: {}", reason)
        throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
    }

    private companion object {
        val log = LoggerFactory.getLogger(GitHubOAuthStrategyAdapter::class.java)
    }
}
