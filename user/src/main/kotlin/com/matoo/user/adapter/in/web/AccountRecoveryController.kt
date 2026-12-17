package com.matoo.user.adapter.`in`.web

import com.matoo.user.adapter.`in`.web.dto.RecoveryConfirmRequest
import com.matoo.user.adapter.`in`.web.dto.RecoveryRequestRequest
import com.matoo.user.application.port.`in`.AccountRecoveryUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Account Recovery", description = "Withdrawn account recovery API (email verification, anonymous)")
@Validated
@RestController
@RequestMapping("/api/v1/users/recovery")
class AccountRecoveryController(
    private val accountRecoveryUseCase: AccountRecoveryUseCase,
) {
    @Operation(
        summary = "Request a recovery code",
        description =
            "Sends a recovery code by email. Callable without authentication. Always answers " +
                "202 Accepted, whether or not the account exists (prevents account enumeration).",
    )
    @PostMapping("/request")
    suspend fun request(
        @Valid
        @RequestBody req: RecoveryRequestRequest,
    ): ResponseEntity<Void> {
        accountRecoveryUseCase.requestRecovery(req.email.value)
        return ResponseEntity.accepted().build()
    }

    @Operation(
        summary = "Submit a recovery code",
        description =
            "Submits the recovery code received by email to restore a withdrawn account. Callable without authentication. " +
                "Every failure, such as a wrong, expired or over-attempted code, answers the same 400 (prevents account enumeration); " +
                "409 while another withdrawal, restore, recovery, password reset or administrator's change of the same account runs, " +
                "503 when the session store does not answer (retry).",
    )
    @PostMapping("/confirm")
    suspend fun confirm(
        @Valid
        @RequestBody req: RecoveryConfirmRequest,
    ): ResponseEntity<Void> {
        accountRecoveryUseCase.confirmRecovery(req.email.value, req.code)
        return ResponseEntity.noContent().build()
    }
}
