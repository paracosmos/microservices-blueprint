package com.matoo.user.domain.model.user

import com.matoo.core.constant.Roles
import java.nio.charset.StandardCharsets

/** Rules for an administrator created at startup; passwords follow NIST SP 800-63B-4 lengths. */
object AdminAccount {
    const val NAME = "admin"
    const val ROLE = Roles.ADMIN
    const val MIN_PASSWORD = 15
    const val MAX_PASSWORD = 128
    private const val MAX_EMAIL_BYTES = 254

    fun normalizeEmail(email: String): String = email.trim().lowercase()

    /** A normalized address with a local part, a dotted domain, no whitespace and at most 254 bytes. */
    fun isEmail(email: String): Boolean {
        val local = email.substringBefore('@', missingDelimiterValue = "")
        val domain = email.substringAfter('@', missingDelimiterValue = "")
        return email.toByteArray(StandardCharsets.UTF_8).size <= MAX_EMAIL_BYTES &&
            local.isNotEmpty() &&
            domain.contains('.') &&
            !domain.startsWith('.') &&
            !domain.endsWith('.') &&
            email.none(Char::isWhitespace)
    }

    fun isPassword(password: String): Boolean = password.codePointCount(0, password.length) in MIN_PASSWORD..MAX_PASSWORD
}
