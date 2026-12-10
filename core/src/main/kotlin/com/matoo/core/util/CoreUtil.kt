package com.matoo.core.util

import java.security.SecureRandom
import java.util.UUID

object CoreUtil {
    private val random = SecureRandom()

    /** A UUIDv7 (RFC 9562 section 5.7): Unix milliseconds, then random bits; ids sort by creation millisecond. */
    fun generateId(): String {
        val msb = (System.currentTimeMillis() shl TIMESTAMP_SHIFT) or VERSION_7 or random.nextInt(RAND_A_BOUND).toLong()
        val lsb = (random.nextLong() and VARIANT_MASK) or Long.MIN_VALUE
        return UUID(msb, lsb).toString()
    }

    private const val TIMESTAMP_SHIFT = 16
    private const val VERSION_7 = 0x7000L
    private const val RAND_A_BOUND = 1 shl 12
    private const val VARIANT_MASK = 0x3FFF_FFFF_FFFF_FFFFL
}
