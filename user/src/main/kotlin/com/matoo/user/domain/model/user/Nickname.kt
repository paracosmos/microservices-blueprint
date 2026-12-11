package com.matoo.user.domain.model.user

/** The public display name: 1 to [MAX] characters after trimming, without control or invisible characters. */
object Nickname {
    const val MAX = 50

    /** The name used when neither the provider nor the email gives a valid one. */
    const val DEFAULT = "member"

    /** Invisible characters that can disguise a name shown to others: zero-width, bidirectional controls, soft hyphen, BOM. */
    private val HIDDEN =
        listOf(
            '\u00AD'..'\u00AD',
            '\u061C'..'\u061C',
            '\u180E'..'\u180E',
            '\u200B'..'\u200F',
            '\u202A'..'\u202E',
            '\u2060'..'\u206F',
            '\uFEFF'..'\uFEFF',
        )

    /** The trimmed nickname, or null when [raw] is not a valid one. */
    fun parseOrNull(raw: String?): String? {
        val value = raw?.trim() ?: return null
        val length = value.codePointCount(0, value.length)
        val visible = value.codePoints().noneMatch(Character::isISOControl) && value.none { c -> HIDDEN.any { c in it } }
        return value.takeIf { visible && length in 1..MAX }
    }

    /** The provider's name, else the email's local part, else [DEFAULT]: an OAuth member always has a valid nickname. */
    fun forOAuth(
        providerName: String?,
        email: String,
    ): String = parseOrNull(providerName) ?: parseOrNull(email.substringBefore('@')) ?: DEFAULT
}
