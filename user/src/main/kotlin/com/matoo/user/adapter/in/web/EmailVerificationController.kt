package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.user.adapter.`in`.web.dto.EmailVerificationConfirmRequest
import com.matoo.user.application.port.`in`.EmailVerificationUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Email Verification", description = "Verifying the signed-in member's email with a mailed link")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/v1/users/me/email-verification")
class EmailVerificationController(
    private val emailVerificationUseCase: EmailVerificationUseCase,
) {
    @Operation(
        summary = "Mail a new link",
        description =
            "Mails the caller (X-User-Id) a new verification link. Sign-up mails the first one, so asking right after it " +
                "answers 429. 404 for a withdrawn member, 409 when the email is already verified, 429 with Retry-After " +
                "too soon after the last mail or over a daily limit, 503 when the limits could not be checked or too " +
                "many mails are being sent.",
    )
    @PostMapping
    suspend fun resend(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Void> {
        emailVerificationUseCase.resend(userId)
        return ResponseEntity.accepted().build()
    }

    @Operation(
        summary = "Verify the email",
        description =
            "Marks the caller's (X-User-Id) email verified. The token works only for the member it was mailed to; a member " +
                "already verified gets 204 with any token. The same 400 for an unknown or expired token, another " +
                "member's token and a withdrawn member; 503 when the token could not be read.",
    )
    @PostMapping("/confirm")
    suspend fun confirm(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @RequestBody req: EmailVerificationConfirmRequest,
    ): ResponseEntity<Void> {
        emailVerificationUseCase.confirm(userId, req.token)
        return ResponseEntity.noContent().build()
    }
}
