package com.matoo.user.adapter.`in`.web

import com.matoo.core.constant.TraceConstants
import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import com.matoo.user.adapter.`in`.web.dto.LocalSignupRequest
import com.matoo.user.adapter.`in`.web.dto.UpdateMeRequest
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.MemberView
import com.matoo.user.application.model.localeOrDefault
import com.matoo.user.application.port.`in`.EmailVerificationUseCase
import com.matoo.user.application.port.`in`.TermsUseCase
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.application.port.`in`.WithdrawalUseCase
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

@Tag(name = "User", description = "Members: sign-up, own profile, nickname, withdrawal, restore")
@Validated
@RestController
@RequestMapping("/api/v1/users")
class UserController(
    private val userUseCase: UserUseCase,
    private val termsUseCase: TermsUseCase,
    private val withdrawalUseCase: WithdrawalUseCase,
    private val emailVerificationUseCase: EmailVerificationUseCase,
) {
    @Operation(
        summary = "Sign up",
        description =
            "Creates a member with email and password and mails a verification link. Callable without authentication. " +
                "An email that is already registered gets 409 (a withdrawn account needs recovery).",
    )
    @PostMapping
    suspend fun signUp(
        @Valid @RequestBody req: LocalSignupRequest,
    ): ResponseEntity<MemberView> {
        val locale = localeOrDefault(req.locale)
        val consents = termsUseCase.signUpConsents(req.agreedTermsIds, locale)
        val member =
            userUseCase.signupLocal(
                LocalSignupCommand(
                    email = req.email.value,
                    password = req.password.value,
                    name = req.nickname,
                    consents = consents,
                    locale = locale,
                ),
            )
        emailVerificationUseCase.signedUp(member.id)
        return ResponseEntity.status(HttpStatus.CREATED).body(member)
    }

    @Operation(summary = "Own profile", description = "The caller's (X-User-Id) profile.")
    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/me")
    suspend fun me(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): MemberView = userUseCase.me(userId)

    @Operation(
        summary = "Change the profile",
        description =
            "Changes the caller's (X-User-Id) nickname, language or both; at least one is required. Posts and comments " +
                "show the new nickname once board has received the change (eventual consistency, usually within seconds). " +
                "400 for an invalid nickname, an unknown locale, or neither given.",
    )
    @SecurityRequirement(name = "bearerAuth")
    @PatchMapping("/me")
    suspend fun updateMe(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
        @Valid @RequestBody req: UpdateMeRequest,
    ): MemberView = userUseCase.changeProfile(userId, req.nickname, req.locale)

    @Operation(
        summary = "Withdraw",
        description =
            "Withdraws the caller's (X-User-Id) account and ends its sessions. The account can be restored " +
                "for the retention (30 days), then it is purged. 404 when already withdrawn; 409 while another " +
                "withdrawal, restore, recovery, password reset or administrator's change of the same account runs, " +
                "503 when the session store does not answer (retry).",
    )
    @SecurityRequirement(name = "bearerAuth")
    @DeleteMapping("/me")
    suspend fun withdraw(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Void> {
        withdrawalUseCase.withdraw(userId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "Restore the account",
        description =
            "Restores the caller's own (X-User-Id) account withdrawn within the retention and ends its sessions. " +
                "Needs an access token from before the withdrawal; afterwards use mail recovery. 404 when not restorable; " +
                "409 while another withdrawal, restore, recovery, password reset or administrator's change of the same account runs, " +
                "503 when the session store does not answer (retry).",
    )
    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/me/restore")
    suspend fun restore(
        @RequestHeader(TraceConstants.HEADER_USER_ID) userId: String,
    ): ResponseEntity<Void> {
        if (!withdrawalUseCase.restore(userId)) throw DomainException(ErrorCode.NOT_FOUND)
        return ResponseEntity.noContent().build()
    }
}
