package com.matoo.user.adapter.`in`.web.dto

import com.matoo.core.constant.EmailType
import com.matoo.core.constant.PasswordType
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid

data class LocalSignupRequest(
    @field:Valid
    @Schema(description = "가입 이메일", example = "user@matoo.com", requiredMode = Schema.RequiredMode.REQUIRED)
    val email: EmailType,
    @field:Valid
    @Schema(
        description = "비밀번호. 최소 8자, 숫자 또는 특수문자 1개 이상 포함.",
        example = "pass1234!",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val password: PasswordType,
    @Schema(description = "표시 이름(선택)", example = "홍길동", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    val name: String?,
)
