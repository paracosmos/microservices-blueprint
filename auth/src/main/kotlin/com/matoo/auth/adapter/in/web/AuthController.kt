package com.matoo.auth.adapter.`in`.web

import com.matoo.auth.adapter.`in`.web.dto.AuthResponse
import com.matoo.auth.adapter.`in`.web.dto.OAuthRequest
import com.matoo.auth.application.model.AuthRequestModel
import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.port.`in`.AuthUseCase
import com.matoo.core.dto.user.LocalSigninRequest
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Auth", description = "인증 API (로컬 로그인, OAuth 로그인)")
@Validated
@RestController
@RequestMapping("/api/v1/auth")
class AuthController(
    private val authUseCase: AuthUseCase
) {

    private val logger = LoggerFactory.getLogger(this::class.java)

    @Operation(
        summary = "로컬 로그인",
        description = "이메일과 비밀번호로 인증하고 액세스/리프레시 토큰을 발급한다. 인증 없이 호출 가능하다."
    )
    @PostMapping("/login")
    suspend fun login(
        @Valid
        @RequestBody request: LocalSigninRequest
    ): AuthResponse {
        val response = authUseCase.auth(
            AuthRequestModel(
                email = request.email.value,
                password = request.password.value
            )
        )
        return AuthResponse(
            accessToken = response.accessToken,
            refreshToken = response.refreshToken
        )
    }

    @Operation(
        summary = "OAuth 로그인",
        description = "OAuth 제공자(Google, Apple)의 인가 코드로 인증하고 액세스/리프레시 토큰을 발급한다. 인증 없이 호출 가능하다."
    )
    @PostMapping("/oauth")
    suspend fun oauth(@RequestBody request: OAuthRequest): AuthResponse {
        val response = authUseCase.oauth(
            OAuthRequestModel(
                code = request.code,
                codeVerifier = request.codeVerifier,
                provider = request.provider,
            )
        )
        return AuthResponse(
            accessToken = response.accessToken,
            refreshToken = response.refreshToken
        )
    }
}
