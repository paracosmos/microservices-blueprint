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

@Tag(name = "User", description = "사용자 API (회원가입, 탈퇴, 복구)")
@Validated
@RestController
@RequestMapping("/api/v1/user")
class UserController(
    private val userUseCase: UserUseCase,
) {
    @Operation(
        summary = "로컬 회원가입",
        description =
            "이메일/비밀번호로 신규 계정을 생성한다. 인증 없이 호출 가능하다. " +
                "이미 등록된 이메일이면 409 Conflict 로 거부한다(탈퇴 계정은 복구 필요).",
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
        summary = "회원 탈퇴",
        description = "호출자 본인(X-User-Id) 계정을 soft-delete 한다.",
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
        summary = "계정 복구",
        description = "호출자 본인(X-User-Id)의 탈퇴 계정을 복구한다. 타인 계정은 복구할 수 없다.",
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
