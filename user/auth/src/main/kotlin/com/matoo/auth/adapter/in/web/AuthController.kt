package com.matoo.auth.adapter.`in`.web

import com.matoo.auth.adapter.`in`.web.dto.OAuthRequest
import com.matoo.auth.adapter.`in`.web.dto.OAuthSignInCodeRequest
import com.matoo.auth.adapter.`in`.web.dto.PasswordChangeRequest
import com.matoo.auth.adapter.`in`.web.dto.RefreshRequest
import com.matoo.auth.adapter.`in`.web.dto.SignInMethodsResponse
import com.matoo.auth.adapter.`in`.web.dto.SignInRequest
import com.matoo.auth.adapter.`in`.web.dto.TokenResponse
import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.port.`in`.AuthUseCase
import com.matoo.auth.domain.model.MfaPending
import com.matoo.auth.domain.model.OAuthOutcome
import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.auth.domain.model.SessionTokens
import com.matoo.auth.domain.model.SignInOutcome
import com.matoo.core.constant.TraceConstants
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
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
                "Too many attempts for one email get 429 with Retry-After. A linkToken from a provider sign-in links " +
                "that provider once the password is right; linkedProvider names it. A member with TOTP on gets 403 " +
                "with mfaToken and expiresIn instead of tokens: send it with a code to /api/v1/auth/mfa/verify.",
    )
    @PostMapping("/signin")
    suspend fun signIn(
        @Valid @RequestBody request: SignInRequest,
    ): ResponseEntity<*> =
        when (val outcome = authUseCase.signIn(request.email, request.password, request.linkToken)) {
            is SignInOutcome.Tokens -> tokens(outcome.tokens)
            is SignInOutcome.MfaRequired -> mfaRequired(outcome.required)
        }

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
                "The linked member signs in; else the active account with the same email when that email is verified " +
                "(the provider is linked); else 409 with linkToken and provider when an account whose email was never " +
                "verified holds it (sign in to it with the token within ten minutes to link), 409 without a token for a " +
                "withdrawn account. 400 for an unknown locale, 401 for a refused code or a provider without a verified " +
                "email, 404 for a provider that is off.",
    )
    @PostMapping("/oauth/{provider}")
    suspend fun oauth(
        @PathVariable provider: String,
        @Valid @RequestBody request: OAuthSignInCodeRequest,
    ): ResponseEntity<*> =
        when (val outcome = authUseCase.oauth(model(provider, request))) {
            is OAuthOutcome.Tokens -> {
                tokens(outcome.tokens)
            }

            is OAuthOutcome.MfaRequired -> {
                mfaRequired(outcome.required)
            }

            is OAuthOutcome.LinkRequired -> {
                // RFC 9457 problem with provider and linkToken as extension members.
                val problem =
                    ProblemDetail.forStatusAndDetail(
                        HttpStatus.CONFLICT,
                        "an account with this email already exists; sign in to it to link this provider",
                    )
                problem.setProperty("provider", outcome.provider.name.lowercase())
                problem.setProperty("linkToken", outcome.linkToken)
                ResponseEntity
                    .status(HttpStatus.CONFLICT)
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problem)
            }
        }

    @Operation(
        summary = "Link a provider",
        description =
            "Links the Google or GitHub account behind the code to the signed-in member. 204, also when already linked; " +
                "409 when it belongs to another member or another account of that provider is linked, " +
                "423 with Retry-After right after a password reset.",
    )
    @PostMapping("/oauth/{provider}/link")
    suspend fun link(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
        @PathVariable provider: String,
        @Valid @RequestBody request: OAuthRequest,
    ): ResponseEntity<Unit> {
        authUseCase.linkOAuth(memberId, model(provider, request))
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Sign-in methods",
        description =
            "The member's ways to sign in: email and password (password), linked providers, TOTP. adminTotpRequired: " +
                "the account holds the admin role, but its tokens leave the role out until TOTP is on.",
    )
    @GetMapping("/identities")
    suspend fun identities(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
    ): SignInMethodsResponse {
        val methods = authUseCase.signInMethods(memberId)
        return SignInMethodsResponse(
            methods.password,
            methods.emailVerified,
            methods.providers,
            methods.totpAvailable,
            methods.totpEnabled,
            methods.recoveryCodesLeft,
            methods.adminTotpRequired,
        )
    }

    @Operation(
        summary = "Unlink a provider",
        description =
            "204; 404 for an unknown or unlinked provider; 409 when it is the last way to sign in. A member with " +
                "TOTP on sends a fresh code in X-MFA-Code: 403 when it is missing, wrong or used, 429 after too many.",
    )
    @DeleteMapping("/identities/{provider}")
    suspend fun unlink(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
        @PathVariable provider: String,
        @RequestHeader(MfaController.CODE_HEADER, required = false) code: String?,
    ): ResponseEntity<Unit> {
        authUseCase.unlinkOAuth(memberId, provider(provider), code)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Change password",
        description =
            "Changes the password of a local account and ends every refresh session of the member. A member with " +
                "TOTP on sends a fresh code in X-MFA-Code, checked after the current password. 204 on success; 403 " +
                "for a wrong current password (type urn:blueprint:problem:wrong-password), a missing one-time code " +
                "(urn:blueprint:problem:mfa-code-required) or a wrong or used one " +
                "(urn:blueprint:problem:mfa-code-wrong); 409 for an account without a password, 429 after too many " +
                "wrong passwords or one-time codes, 503 when the sessions could not be ended.",
    )
    @PostMapping("/password")
    suspend fun changePassword(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
        @Valid @RequestBody request: PasswordChangeRequest,
        @RequestHeader(MfaController.CODE_HEADER, required = false) code: String?,
    ): ResponseEntity<Unit> {
        authUseCase.changePassword(memberId, request.currentPassword, request.newPassword.value, code)
        return ResponseEntity.noContent().build()
    }

    private fun provider(name: String): OAuthProvider =
        OAuthProvider.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    private fun model(
        provider: String,
        request: OAuthRequest,
    ) = OAuthRequestModel(
        code = request.code,
        codeVerifier = request.codeVerifier,
        provider = provider(provider),
        redirectUri = request.redirectUri,
    )

    private fun model(
        provider: String,
        request: OAuthSignInCodeRequest,
    ) = OAuthRequestModel(
        code = request.code,
        codeVerifier = request.codeVerifier,
        provider = provider(provider),
        redirectUri = request.redirectUri,
        locale = request.locale,
    )

    /** 403 with the token that finishes the sign-in: an RFC 9457 problem with mfaToken and expiresIn. */
    private fun mfaRequired(pending: MfaPending): ResponseEntity<ProblemDetail> {
        val problem =
            ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "a one-time code from the authenticator app is required")
        problem.setProperty("mfaToken", pending.mfaToken)
        problem.setProperty("expiresIn", pending.expiresIn)
        return ResponseEntity
            .status(HttpStatus.FORBIDDEN)
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }

    // RFC 6749 section 5.1: responses with tokens must not be cached.
    private fun tokens(tokens: SessionTokens): ResponseEntity<TokenResponse> =
        ResponseEntity
            .ok()
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.PRAGMA, "no-cache")
            .body(TokenResponse.of(tokens))
}
