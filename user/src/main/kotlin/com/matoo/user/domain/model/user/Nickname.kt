package com.matoo.user.domain.model.user

/** The public display name: 1 to [MAX] characters after trimming, without control or invisible characters. */
object Nickname {
    const val MAX = 50

    /** The name used when neither the provider nor the email gives a valid one. */
    const val DEFAULT = "member"

    /**
     * Characters that render blank or invisible and can disguise a name shown to others: format
     * characters (zero-width, bidirectional controls, soft hyphen, BOM, tags), Hangul fillers, the
     * Braille blank, the combining grapheme joiner and variation selectors. The same list as the Rust services.
     */
    @Suppress("MagicNumber")
    private val HIDDEN =
        listOf(
            0x00AD..0x00AD,
            0x034F..0x034F,
            0x061C..0x061C,
            0x115F..0x1160,
            0x180E..0x180E,
            0x200B..0x200F,
            0x202A..0x202E,
            0x2060..0x206F,
            0x2800..0x2800,
            0x3164..0x3164,
            0xFE00..0xFE0F,
            0xFEFF..0xFEFF,
            0xFFA0..0xFFA0,
            0xFFF9..0xFFFB,
            0x1D173..0x1D17A,
            0xE0000..0xE007F,
            0xE0100..0xE01EF,
        )

    /** The trimmed nickname, or null when [raw] is not a valid one. */
    fun parseOrNull(raw: String?): String? {
        val value = raw?.trim() ?: return null
        val length = value.codePointCount(0, value.length)
        val visible = value.codePoints().noneMatch { c -> Character.isISOControl(c) || HIDDEN.any { c in it } }
        return value.takeIf { visible && length in 1..MAX }
    }

    /**
     * The provider's name, else [DEFAULT]: an OAuth member always has a valid nickname. The email is
     * never used, since the nickname is public; the member can change it.
     */
    fun forOAuth(providerName: String?): String = parseOrNull(providerName) ?: DEFAULT
}
