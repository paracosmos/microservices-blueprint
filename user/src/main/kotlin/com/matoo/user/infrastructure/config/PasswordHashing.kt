package com.matoo.user.infrastructure.config

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder

/**
 * Argon2id for new hashes (OWASP Password Storage Cheat Sheet: m=19 MiB, t=2, p=1), stored as a
 * plain PHC string like the Rust services, so a hash works on either backend. Hashes made by
 * earlier versions with bcrypt still verify and are replaced at the next sign-in.
 */
class PasswordHashing(
    private val argon2: PasswordEncoder = Argon2PasswordEncoder(SALT_BYTES, HASH_BYTES, PARALLELISM, MEMORY_KIB, ITERATIONS),
) : PasswordEncoder by argon2 {
    private val legacy = BCryptPasswordEncoder()

    override fun matches(
        rawPassword: CharSequence?,
        encodedPassword: String?,
    ): Boolean =
        when {
            encodedPassword == null -> false
            encodedPassword.startsWith(ARGON2_PREFIX) -> argon2.matches(rawPassword, encodedPassword)
            else -> legacy.matches(rawPassword, encodedPassword)
        }

    override fun upgradeEncoding(encodedPassword: String?): Boolean = encodedPassword != null && !encodedPassword.startsWith(ARGON2_PREFIX)

    private companion object {
        const val ARGON2_PREFIX = "\$argon2"
        const val SALT_BYTES = 16
        const val HASH_BYTES = 32
        const val PARALLELISM = 1
        const val MEMORY_KIB = 19_456
        const val ITERATIONS = 2
    }
}
