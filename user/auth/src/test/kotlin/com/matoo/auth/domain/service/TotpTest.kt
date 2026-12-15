package com.matoo.auth.domain.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** RFC 4226 appendix D, RFC 6238 appendix B and RFC 4648 section 10 vectors; the Rust module checks the same. */
class TotpTest {
    private val rfcSecret = "12345678901234567890".toByteArray()

    @Test
    fun `hotp matches RFC 4226 appendix D`() {
        val want = listOf(755224, 287082, 359152, 969429, 338314, 254676, 287922, 162583, 399871, 520489)
        want.forEachIndexed { counter, code -> assertEquals(code, Totp.hotp(rfcSecret, counter.toLong(), 6), "counter $counter") }
    }

    @Test
    fun `totp matches RFC 6238 appendix B for SHA-1`() {
        val vectors =
            listOf(
                59L to 94287082,
                1111111109L to 7081804,
                1111111111L to 14050471,
                1234567890L to 89005924,
                2000000000L to 69279037,
                20000000000L to 65353130,
            )
        for ((time, code) in vectors) assertEquals(code, Totp.hotp(rfcSecret, time / Totp.STEP_SECS, 8), "T = $time")
    }

    @Test
    fun `one step of drift is accepted and no more`() {
        val now = 1_700_000_000L
        val step = now / Totp.STEP_SECS
        assertEquals(step, Totp.matchingStep(rfcSecret, Totp.codeAt(rfcSecret, now), now))
        assertEquals(step - 1, Totp.matchingStep(rfcSecret, Totp.codeAt(rfcSecret, now - 30), now))
        assertEquals(step + 1, Totp.matchingStep(rfcSecret, Totp.codeAt(rfcSecret, now + 30), now))
        assertNull(Totp.matchingStep(rfcSecret, Totp.codeAt(rfcSecret, now - 60), now))
        assertNull(Totp.matchingStep(rfcSecret, Totp.codeAt(rfcSecret, now + 60), now))
    }

    @Test
    fun `malformed codes never match`() {
        val now = 1_700_000_000L
        for (bad in listOf("", "12345", "1234567", "12345a", " 12345", "１２３４５６", Totp.codeAt(rfcSecret, now) + " ")) {
            assertNull(Totp.matchingStep(rfcSecret, bad, now), bad)
        }
    }

    @Test
    fun `base32 follows RFC 4648 without padding`() {
        val vectors =
            listOf(
                "" to "",
                "f" to "MY",
                "fo" to "MZXQ",
                "foo" to "MZXW6",
                "foob" to "MZXW6YQ",
                "fooba" to "MZXW6YTB",
                "foobar" to "MZXW6YTBOI",
            )
        for ((input, want) in vectors) assertEquals(want, Totp.base32(input.toByteArray()))
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", Totp.base32(rfcSecret))
        assertEquals(20, Totp.newSecret().size)
    }

    @Test
    fun `the uri names the issuer and account and carries the secret`() {
        assertEquals(
            "otpauth://totp/Blueprint:kim%20lee%2B1%40example.com?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ" +
                "&issuer=Blueprint&algorithm=SHA1&digits=6&period=30",
            Totp.uri("Blueprint", "kim lee+1@example.com", rfcSecret),
        )
    }
}
