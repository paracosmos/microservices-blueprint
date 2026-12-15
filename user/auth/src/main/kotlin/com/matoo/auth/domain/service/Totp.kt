package com.matoo.auth.domain.service

import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Time-based one-time passwords (RFC 6238) as authenticator apps generate them: HMAC-SHA-1, 6 digits,
 * 30-second steps, one step of drift either side (RFC 6238 section 5.2). The same rules and test vectors
 * as the Rust auth module (services/user/auth/src/mfa.rs).
 */
object Totp {
    /** Bytes of a secret: 160 bits, as RFC 4226 section 4 recommends. */
    const val SECRET_BYTES = 20
    const val STEP_SECS = 30L
    const val DIGITS = 6
    private const val DRIFT_STEPS = 1L

    private val random = SecureRandom()
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** Whether [code] is shaped like an authenticator code; anything else is tried as a recovery code. */
    fun isCode(code: String): Boolean = code.length == DIGITS && code.all { it in '0'..'9' }

    /** A new secret from the platform's CSPRNG. */
    fun newSecret(): ByteArray = ByteArray(SECRET_BYTES).also(random::nextBytes)

    /** HOTP (RFC 4226 section 5.3): HMAC-SHA-1 of the counter, dynamic truncation, [digits] digits. */
    @Suppress("MagicNumber")
    fun hotp(
        secret: ByteArray,
        counter: Long,
        digits: Int = DIGITS,
    ): Int {
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(secret, "HmacSHA1")) }
        val hash = mac.doFinal(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(counter).array())
        val offset = hash.last().toInt() and 0x0f
        val binary =
            ((hash[offset].toInt() and 0x7f) shl 24) or
                ((hash[offset + 1].toInt() and 0xff) shl 16) or
                ((hash[offset + 2].toInt() and 0xff) shl 8) or
                (hash[offset + 3].toInt() and 0xff)
        var modulus = 1
        repeat(digits) { modulus *= 10 }
        return binary % modulus
    }

    /** The code for [unixSecs], zero-padded. */
    fun codeAt(
        secret: ByteArray,
        unixSecs: Long,
    ): String = format(hotp(secret, unixSecs / STEP_SECS))

    /**
     * The step [code] belongs to when it is right for [unixSecs] within the drift window; null otherwise.
     * Every candidate is computed and compared in constant time.
     */
    fun matchingStep(
        secret: ByteArray,
        code: String,
        unixSecs: Long,
    ): Long? {
        if (!isCode(code)) return null
        val now = unixSecs / STEP_SECS
        var found: Long? = null
        for (step in (now - DRIFT_STEPS).coerceAtLeast(0)..(now + DRIFT_STEPS)) {
            val want = format(hotp(secret, step)).toByteArray()
            if (MessageDigest.isEqual(want, code.toByteArray())) found = step
        }
        return found
    }

    /** RFC 4648 Base32 without padding, as authenticator apps expect. */
    @Suppress("MagicNumber")
    fun base32(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size + 4) / 5 * 8)
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                out.append(ALPHABET[(buffer shr bits) and 0x1f])
            }
        }
        if (bits > 0) out.append(ALPHABET[(buffer shl (5 - bits)) and 0x1f])
        return out.toString()
    }

    /** `otpauth://` URI (Google Authenticator Key Uri Format, parameters spelled out for other apps). */
    fun uri(
        issuer: String,
        account: String,
        secret: ByteArray,
    ): String {
        val i = percent(issuer)
        return "otpauth://totp/$i:${percent(account)}?secret=${base32(secret)}&issuer=$i" +
            "&algorithm=SHA1&digits=$DIGITS&period=$STEP_SECS"
    }

    /** Percent-encodes everything but RFC 3986 unreserved characters. */
    private fun percent(s: String): String =
        URLEncoder
            .encode(s, StandardCharsets.UTF_8)
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")

    private fun format(code: Int): String = code.toString().padStart(DIGITS, '0')
}
