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

@Tag(name = "Account Recovery", description = "탈퇴 계정 복구 API (이메일 검증 기반, 익명)")
@Validated
@RestController
@RequestMapping("/api/v1/user/recovery")
class AccountRecoveryController(
    private val accountRecoveryUseCase: AccountRecoveryUseCase,
) {
    @Operation(
        summary = "복구 코드 요청",
        description =
            "이메일로 복구 코드를 발송한다. 인증 없이 호출 가능하다. 계정 존재 여부와 무관하게 " +
                "항상 202 Accepted 로 균일 응답한다(계정 열거 방지).",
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
        summary = "복구 코드 제출",
        description =
            "이메일로 받은 복구 코드를 제출해 탈퇴 계정을 복구한다. 인증 없이 호출 가능하다. " +
                "코드 불일치/만료/시도 초과 등 모든 실패는 동일한 400 으로 응답한다(계정 열거 방지).",
    )
    @PostMapping("/confirm")
    suspend fun confirm(
        @Valid
        @RequestBody req: RecoveryConfirmRequest,
    ): ResponseEntity<Void> {
        accountRecoveryUseCase.confirmRecovery(req.email.value, req.code)
        return ResponseEntity.ok().build()
    }
}
