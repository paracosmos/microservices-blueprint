package com.matoo.user.adapter.`in`.web

import com.matoo.user.adapter.`in`.web.dto.PasswordResetConfirmRequest
import com.matoo.user.adapter.`in`.web.dto.PasswordResetRequest
import com.matoo.user.application.port.`in`.PasswordResetUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Password Reset", description = "Forgotten password reset with a mailed code (anonymous)")
@Validated
@RestController
@RequestMapping("/api/v1/users/password-reset")
class PasswordResetController(
    private val passwordResetUseCase: PasswordResetUseCase,
) {
    @Operation(
        summary = "Request a reset code",
        description =
            "Mails a reset code to an active member with a password. Callable without authentication. Answers 202 " +
                "whether or not the account exists (prevents account enumeration).",
    )
    @PostMapping("/request")
    suspend fun request(
        @Valid @RequestBody req: PasswordResetRequest,
    ): ResponseEntity<Void> {
        passwordResetUseCase.requestReset(req.email.value)
        return ResponseEntity.accepted().build()
    }

    @Operation(
        summary = "Set a new password with the code",
        description =
            "Stores the new password, ends every session of the member and mails a notice. An account whose email was not " +
                "verified also loses its linked providers. Callable without authentication. 400 for a password outside the " +
                "length policy, and the same 400 for every wrong email or code; 409 while another change to the account runs, " +
                "503 when the code or session store does not answer (the password did not change, retry).",
    )
    @PostMapping("/confirm")
    suspend fun confirm(
        @Valid @RequestBody req: PasswordResetConfirmRequest,
    ): ResponseEntity<Void> {
        passwordResetUseCase.confirmReset(req.email.value, req.code, req.newPassword.value)
        return ResponseEntity.noContent().build()
    }
}
