package com.matoo.auth.adapter.`in`.web

import com.matoo.auth.adapter.`in`.web.dto.MfaCodeRequest
import com.matoo.auth.adapter.`in`.web.dto.MfaVerifyRequest
import com.matoo.auth.adapter.`in`.web.dto.TokenResponse
import com.matoo.auth.adapter.`in`.web.dto.TotpSetupResponse
import com.matoo.auth.application.port.`in`.AuthUseCase
import com.matoo.auth.application.port.`in`.MfaUseCase
import com.matoo.core.constant.TraceConstants
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * Two-step sign-in with TOTP (RFC 6238). Every route is 404 while auth.mfa is off. A step-up code travels in
 * X-MFA-Code, a header and not a body, because DELETE content has no defined meaning (RFC 9110 section 9.3.5).
 */
@Tag(name = "Auth", description = "Two-step sign-in with TOTP")
@Validated
@RestController
@RequestMapping("/api/v1/auth/mfa")
class MfaController(
    private val authUseCase: AuthUseCase,
    private val mfaUseCase: MfaUseCase,
) {
    @Operation(
        summary = "Finish a sign-in with a code",
        description =
            "Trades the mfaToken of a sign-in that answered 403 and a code from the authenticator app for the token " +
                "pair. 401 for an unknown or expired token or a wrong or used code, 429 after too many wrong codes.",
    )
    @PostMapping("/verify")
    suspend fun verify(
        @Valid @RequestBody request: MfaVerifyRequest,
    ): ResponseEntity<TokenResponse> =
        ResponseEntity
            .ok()
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.PRAGMA, "no-cache")
            .body(TokenResponse.of(authUseCase.verifyMfa(request.mfaToken, request.code)))

    @Operation(
        summary = "Start the TOTP setup",
        description =
            "A new secret (Base32 and an otpauth:// URI for a QR code) that waits 10 minutes for its first code. " +
                "409 when TOTP is on.",
    )
    @PostMapping("/totp/setup")
    suspend fun setup(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
    ): ResponseEntity<TotpSetupResponse> {
        val setup = mfaUseCase.setup(memberId)
        return ResponseEntity
            .ok()
            .cacheControl(CacheControl.noStore())
            .body(TotpSetupResponse(setup.secret, setup.otpauthUri, setup.expiresIn))
    }

    @Operation(
        summary = "Turn TOTP on",
        description = "204 once the first code of the waiting secret is right; 403 for a wrong or used code, 409 when no setup waits.",
    )
    @PostMapping("/totp/activate")
    suspend fun activate(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
        @Valid @RequestBody request: MfaCodeRequest,
    ): ResponseEntity<Unit> {
        mfaUseCase.activate(memberId, request.code)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Turn TOTP off",
        description = "Deletes the secret after a fresh code in X-MFA-Code. 403 for a missing, wrong or used code, 409 when TOTP is off.",
    )
    @DeleteMapping("/totp")
    suspend fun disable(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
        @RequestHeader(CODE_HEADER, required = false) code: String?,
    ): ResponseEntity<Unit> {
        mfaUseCase.disable(memberId, code)
        return ResponseEntity.noContent().build()
    }

    companion object {
        const val CODE_HEADER = "X-MFA-Code"
    }
}
