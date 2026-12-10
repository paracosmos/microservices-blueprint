package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.user.adapter.`in`.web.dto.LocalSignupRequest
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.port.`in`.UserUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "User", description = "User API (sign-up, withdrawal, recovery)")
@Validated
@RestController
@RequestMapping("/api/v1/user")
class UserController(
    private val userUseCase: UserUseCase,
) {
    @Operation(
        summary = "Local sign-up",
        description =
            "Creates a new account with email and password. Callable without authentication. " +
                "An email that is already registered is rejected with 409 Conflict (a withdrawn account needs recovery).",
    )
    @PostMapping("/signup/local")
    suspend fun signupLocal(
        @Valid
        @RequestBody req: LocalSignupRequest,
    ): ResponseEntity<Void> {
        val isNew =
            userUseCase.signupLocal(
                LocalSignupCommand(
                    email = req.email.value,
                    password = req.password.value,
                    name = req.name,
                ),
            )
        val status = if (isNew) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).build()
    }

    @Operation(
        summary = "Withdraw",
        description = "Soft-deletes the caller's own (X-User-Id) account.",
    )
    @SecurityRequirement(name = "bearerAuth")
    @DeleteMapping("/signoff")
    suspend fun signoff(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Void> {
        userUseCase.signoff(userId)
        return ResponseEntity.ok().build()
    }

    @Operation(
        summary = "Restore the account",
        description = "Restores the caller's own (X-User-Id) withdrawn account. Another user's account cannot be restored.",
    )
    @SecurityRequirement(name = "bearerAuth")
    @PatchMapping("/restore")
    suspend fun restore(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Void> {
        userUseCase.restore(userId)
        return ResponseEntity.ok().build()
    }
}
