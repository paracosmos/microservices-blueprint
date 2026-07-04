package com.matoo.user.adapter.`in`.api

import com.matoo.core.dto.user.LocalSigninRequest
import com.matoo.core.dto.user.OAuthSigninRequest
import com.matoo.core.dto.user.SigninResponse
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.toCommand
import com.matoo.user.application.model.toResponse
import com.matoo.user.application.port.`in`.UserUseCase
import io.swagger.v3.oas.annotations.Hidden
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Hidden
@Validated
@RestController
@RequestMapping("/api/v1/user/internal")
class UserInternalController(
    private val userUseCase: UserUseCase,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @PostMapping("/signin/local")
    suspend fun signinLocal(
        @RequestBody req: LocalSigninRequest,
    ): ResponseEntity<SigninResponse> {
        // 요청 전체를 로깅하면 평문 비밀번호(PasswordType.value)가 남는다. 안전 필드만 로깅한다.
        logger.info("signinLocal email={}", req.email.value)
        val res =
            userUseCase.signinLocal(
                LocalSigninCommand(email = req.email.value, password = req.password.value),
            )
        val body = res.toResponse()
        return ResponseEntity.ok(body)
    }

    @PostMapping("/signin/oauth")
    suspend fun signinOAuth(
        @RequestBody req: OAuthSigninRequest,
    ): ResponseEntity<SigninResponse> {
        logger.info("signinOAuth email={}, provider={}", req.email.value, req.oauthProvider)
        val res = userUseCase.signinOAuth(req.toCommand())
        val body = res.toResponse()
        return ResponseEntity.ok(body)
    }
}
