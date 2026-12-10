package com.matoo.auth.infrastructure.config

import org.springframework.boot.context.properties.ConfigurationProperties

/** The `auth` block: the same keys and defaults as the Rust services (APP__AUTH__*). */
@ConfigurationProperties(prefix = "auth")
data class AuthProperties(
    val refresh: Refresh = Refresh(),
    val signIn: SignIn = SignIn(),
) {
    /** Opaque refresh tokens in Redis, rotated on every use. */
    data class Refresh(
        val ttlSecs: Long = 1_209_600,
        /** How long a just-rotated token may still rotate, for two requests at the same moment. */
        val graceSecs: Long = 10,
    )

    /** More than [maxFailures] attempts without a success within [windowSecs] lock the email. */
    data class SignIn(
        val maxFailures: Long = 5,
        val windowSecs: Long = 900,
    )
}
