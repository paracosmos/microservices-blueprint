package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.user.adapter.`in`.web.dto.LocalSignupRequest
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.MemberView
import com.matoo.user.application.port.`in`.TermsUseCase
import com.matoo.user.application.port.`in`.UserUseCase
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "User", description = "Members: sign-up, own profile, withdrawal, restore")
@Validated
@RestController
@RequestMapping("/api/v1/users")
class UserController(
    private val userUseCase: UserUseCase,
    private val termsUseCase: TermsUseCase,
) {
    @Operation(
        summary = "Sign up",
        description =
            "Creates a member with email and password. Callable without authentication. " +
                "An email that is already registered gets 409 (a withdrawn account needs recovery).",
    )
    @PostMapping
    suspend fun signUp(
        @Valid @RequestBody req: LocalSignupRequest,
    ): ResponseEntity<MemberView> {
        val consents = termsUseCase.signUpConsents(req.agreedTermsIds)
        val member =
            userUseCase.signupLocal(
                LocalSignupCommand(
                    email = req.email.value,
                    password = req.password.value,
                    name = req.nickname,
                    consents = consents,
                ),
            )
        return ResponseEntity.status(HttpStatus.CREATED).body(member)
    }

    @Operation(summary = "Own profile", description = "The caller's (X-User-Id) profile.")
    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/me")
    suspend fun me(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): MemberView = userUseCase.me(userId)

    @Operation(summary = "Withdraw", description = "Soft-deletes the caller's (X-User-Id) account.")
    @SecurityRequirement(name = "bearerAuth")
    @DeleteMapping("/me")
    suspend fun withdraw(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Void> {
        userUseCase.signoff(userId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Restore the account",
        description = "Restores the caller's own (X-User-Id) withdrawn account. Another member's account cannot be restored.",
    )
    @SecurityRequirement(name = "bearerAuth")
    @PatchMapping("/me/restore")
    suspend fun restore(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Void> {
        userUseCase.restore(userId)
        return ResponseEntity.ok().build()
    }
}
