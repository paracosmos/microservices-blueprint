package com.matoo.auth.infrastructure.config

import org.springframework.boot.context.properties.ConfigurationProperties

/** The `auth` block: the same keys and defaults as the Rust services (APP__AUTH__*). */
@ConfigurationProperties(prefix = "auth")
data class AuthProperties(
    val refresh: Refresh = Refresh(),
    val signIn: SignIn = SignIn(),
    val mfa: Mfa = Mfa(),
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

    /** Two-step sign-in with TOTP. Enabled without a 32-byte key, the service does not start. */
    data class Mfa(
        val enabled: Boolean = false,
        /** The current key: 32 bytes in Base64 (APP__AUTH__MFA__ENCRYPTION_KEY). */
        val encryptionKey: String = "",
        /** Version of the current key, 1 to 32767, stored with every secret it seals. */
        val keyVersion: Int = 1,
        /** Retired keys that still open older secrets: `<version>:<base64>`, comma-separated. */
        val previousKeys: String = "",
        /** The name authenticator apps show next to the account. */
        val issuer: String = "Blueprint",
        /** Seconds between the first factor and the code. */
        val challengeSecs: Long = 300,
        /** Seconds a new secret waits for its first code. */
        val enrollSecs: Long = 600,
    ) {
        override fun toString(): String =
            "Mfa(enabled=$enabled, encryptionKey=***, keyVersion=$keyVersion, previousKeys=***, issuer=$issuer)"
    }
}
