package com.matoo.user.infrastructure.config.recovery

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "recovery")
data class RecoveryProperties(
    /** 복구 코드 길이(Base32 문자 수). 8 이면 약 40bit. */
    val codeLength: Int = 8,
    /** 코드/시도 카운터 TTL(초). 기본 10분. */
    val ttlSeconds: Long = 600,
    /** 허용 최대 시도 횟수. 초과 시 코드 무효화. */
    val maxAttempts: Int = 5,
)
