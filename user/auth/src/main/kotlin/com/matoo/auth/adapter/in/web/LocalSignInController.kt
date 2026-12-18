package com.matoo.auth.adapter.`in`.web

import com.matoo.auth.adapter.`in`.web.dto.LocalLinkRequest
import com.matoo.auth.application.port.`in`.LocalSignInUseCase
import com.matoo.core.constant.TraceConstants
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** Links an email and password sign-in (the `local` identity) to a signed-in member who has none. */
@Tag(name = "Auth", description = "Email and password sign-in for an account made with a provider")
@Validated
@RestController
@RequestMapping("/api/v1/auth/identities/local")
class LocalSignInController(
    private val localSignInUseCase: LocalSignInUseCase,
) {
    @Operation(
        summary = "Mail a code to add an email and password sign-in",
        description =
            "Mails a code to the account address. 202 once the mail is sent; 401 without a member, 409 when the " +
                "account has a password, 429 with Retry-After while the last code is recent or its attempts are " +
                "used up, 503 when the mail could not be sent (the code is dropped).",
    )
    @PostMapping("/code")
    suspend fun sendCode(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
    ): ResponseEntity<Unit> {
        localSignInUseCase.sendCode(memberId)
        return ResponseEntity.accepted().build()
    }

    @Operation(
        summary = "Add an email and password sign-in",
        description =
            "Stores the password with the mailed code; the email counts as verified and sessions are kept. A member " +
                "with TOTP on sends a fresh code in X-MFA-Code, checked after the mailed code. 204; 400 for a " +
                "password outside 15 to 128 characters or a wrong or expired code, 401 without a member, 403 for a " +
                "missing (urn:blueprint:problem:mfa-code-required) or wrong one-time code " +
                "(urn:blueprint:problem:mfa-code-wrong), 409 when a password exists, 423 with Retry-After right " +
                "after a password reset, 429 after too many wrong one-time codes, 503 when a store does not answer.",
    )
    @PostMapping
    suspend fun link(
        @RequestHeader(TraceConstants.HEADER_USER_ID) memberId: String,
        @Valid @RequestBody request: LocalLinkRequest,
        @RequestHeader(MfaController.CODE_HEADER, required = false) mfaCode: String?,
    ): ResponseEntity<Unit> {
        localSignInUseCase.link(memberId, request.code, request.password.value, mfaCode)
        return ResponseEntity.noContent().build()
    }
}
