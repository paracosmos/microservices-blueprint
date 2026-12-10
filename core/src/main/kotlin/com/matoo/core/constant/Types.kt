package com.matoo.core.constant

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonValue
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

/** Entity ids: UUIDv7 strings (36 characters), as in the Rust services; rows from before keep their ULIDs. */
typealias IdType = String

data class EmailType
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    constructor(
        @field:NotBlank(message = "이메일은 필수 입력 값입니다.")
        @field:Email(message = "올바른 이메일 형식을 입력해주세요.")
        val value: String,
    ) {
        companion object {
            fun of(raw: String) = EmailType(raw)
        }

        @JsonValue fun toJson(): String = value
    }

data class PasswordType
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    constructor(
        // NIST SP 800-63B-4: at least 15 characters when the password is the only factor,
        // no composition rules. The upper bound keeps hashing cheap.
        @field:Size(min = 15, max = 128, message = "비밀번호는 15자 이상 128자 이하여야 합니다.")
        val value: String,
    ) {
        companion object {
            fun of(raw: String) = PasswordType(raw)
        }

        @JsonValue fun toJson(): String = value

        // Defense in depth: mask the password so plain text never shows in log or debug output.
        override fun toString(): String = "PasswordType(value=***)"
    }
