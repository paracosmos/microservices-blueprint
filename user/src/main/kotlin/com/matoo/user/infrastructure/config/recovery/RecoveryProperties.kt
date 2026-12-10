package com.matoo.user.infrastructure.config.recovery

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "recovery")
data class RecoveryProperties(
    /** Recovery code length (Base32 characters). 8 gives about 40 bits. */
    val codeLength: Int = 8,
    /** Code and attempt counter TTL (seconds). 10 minutes by default. */
    val ttlSeconds: Long = 600,
    /** Maximum attempts allowed. The code is invalidated beyond it. */
    val maxAttempts: Int = 5,
)
