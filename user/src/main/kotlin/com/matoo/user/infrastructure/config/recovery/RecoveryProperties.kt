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
    /** A new code for the same email is refused this long after the last (seconds). */
    val cooldownSeconds: Long = 60,
) {
    init {
        require(codeLength in MIN_CODE_LENGTH..MAX_CODE_LENGTH) { "recovery.code-length must be $MIN_CODE_LENGTH to $MAX_CODE_LENGTH" }
        require(ttlSeconds > 0 && maxAttempts > 0) { "recovery.ttl-seconds and recovery.max-attempts must be positive" }
        require(
            cooldownSeconds in 1 until ttlSeconds,
        ) { "recovery.cooldown-seconds must be 1 or more and shorter than recovery.ttl-seconds" }
    }

    private companion object {
        // 6 letters are 30 bits.
        const val MIN_CODE_LENGTH = 6
        const val MAX_CODE_LENGTH = 32
    }
}
