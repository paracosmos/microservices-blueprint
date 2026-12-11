package com.matoo.auth.adapter.`in`.web

import com.matoo.auth.adapter.`in`.web.dto.OAuthRequest
import com.matoo.auth.adapter.`in`.web.dto.PasswordChangeRequest
import com.matoo.auth.adapter.`in`.web.dto.RefreshRequest
import com.matoo.auth.adapter.`in`.web.dto.SignInRequest
import com.matoo.auth.adapter.`in`.web.dto.TokenResponse
import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.port.`in`.AuthUseCase
import com.matoo.auth.domain.model.SessionTokens
import com.matoo.core.constant.TraceConstants
import com.matoo.core.dto.OAuthProvider
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@Tag(name = "Auth", description = "Sign-in, refresh, sign-out and OAuth sign-in")
@Validated
@RestController
@RequestMapping("/api/v1/auth")
class AuthController(
    private val authUseCase: AuthUseCase,
) {
    @Operation(
        summary = "Sign in",
        description =
            "Checks email and password and starts a session. An unknown email and a wrong password get the same 401. " +
                "Too many attempts for one email get 429 with Retry-After.",
    )
    @PostMapping("/signin")
    suspend fun signIn(
        @Valid @RequestBody request: SignInRequest,
    ): ResponseEntity<TokenResponse> = tokens(authUseCase.signIn(request.email, request.password))

    @Operation(
        summary = "Refresh",
        description =
            "Spends a refresh token and returns a new pair. A spent token presented again after the grace window " +
                "revokes the session (RFC 9700 4.14.2).",
    )
    @PostMapping("/refresh")
    suspend fun refresh(
        @Valid @RequestBody request: RefreshRequest,
    ): ResponseEntity<TokenResponse> = tokens(authUseCase.refresh(request.refreshToken))

    @Operation(summary = "Sign out", description = "Ends the session of the refresh token. 204, also for an unknown token.")
    @PostMapping("/signout")
    suspend fun signOut(
        @Valid @RequestBody request: RefreshRequest,
    ): ResponseEntity<Unit> {
        authUseCase.signOut(request.refreshToken)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "OAuth sign-in",
        description =
            "Exchanges a Google or GitHub authorization code (with its PKCE verifier) and starts a session. " +
                "401 for a refused code or a provider without a verified email, 409 when another account holds the email, " +
                "404 for a provider that is off.",
    )
    @PostMapping("/oauth/{provider}")
    suspend fun oauth(
        @PathVariable provider: String,
        @Valid @RequestBody request: OAuthRequest,
    ): ResponseEntity<TokenResponse> {
        val oauthProvider =
            OAuthProvider.entries.firstOrNull { it.name.equals(provider, ignoreCase = true) }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return tokens(
            authUseCase.oauth(
                OAuthRequestModel(
                    code = request.code,
                    codeVerifier = request.codeVerifier,
                    provider = oauthProvider,
                    redirectUri = request.redirectUri,
                ),
            ),
        )
    }

    @Operation(
        summary = "Change password",
        description =
            "Changes the password of a local account and ends every refresh session of the member. " +
                "204 on success, 403 for a wrong current password, 409 for an account without a password, " +
                "429 after too many failures, 503 when the sessions could not be ended.",
    )
    @PostMapping("/password")
    suspend fun changePassword(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
        @Valid @RequestBody request: PasswordChangeRequest,
    ): ResponseEntity<Unit> {
        authUseCase.changePassword(memberId, request.currentPassword, request.newPassword.value)
        return ResponseEntity.noContent().build()
    }

    // RFC 6749 section 5.1: responses with tokens must not be cached.
    private fun tokens(tokens: SessionTokens): ResponseEntity<TokenResponse> =
        ResponseEntity
            .ok()
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.PRAGMA, "no-cache")
            .body(TokenResponse.of(tokens))
}
