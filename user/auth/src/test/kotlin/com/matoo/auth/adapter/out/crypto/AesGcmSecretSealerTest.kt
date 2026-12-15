package com.matoo.auth.adapter.out.crypto

import com.matoo.auth.application.port.out.StoredTotp
import com.matoo.auth.infrastructure.config.AuthProperties
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AesGcmSecretSealerTest {
    private fun key(byte: Int): String = Base64.getEncoder().encodeToString(ByteArray(32) { byte.toByte() })

    private fun mfa(
        current: String = key(7),
        version: Int = 1,
        previous: String = "",
    ) = AuthProperties.Mfa(enabled = true, encryptionKey = current, keyVersion = version, previousKeys = previous)

    private fun sealer(mfa: AuthProperties.Mfa = mfa()) = AesGcmSecretSealer(AuthProperties(mfa = mfa))

    private val secret = "12345678901234567890".toByteArray()

    @Test
    fun `a sealed secret opens only for its member and key`() {
        val sealer = sealer()
        val stored = sealer.seal("m-1", secret)
        assertEquals(64, stored.sealed.length, "fits VARCHAR(128) with room")
        assertEquals(1, stored.keyVersion.toInt())
        assertNotEquals(stored, sealer.seal("m-1", secret), "fresh nonce")
        assertContentEquals(secret, sealer.open("m-1", stored))
        assertNull(sealer.open("m-2", stored), "bound to the row")
        assertNull(sealer(mfa(key(8))).open("m-1", stored))
        assertNull(sealer.open("m-1", stored.copy(keyVersion = 2)), "no key of that version")
        assertNull(sealer.open("m-1", StoredTotp("not base64!", 1)))
        assertNull(sealer.open("m-1", StoredTotp("AAAA", 1)))
    }

    @Test
    fun `a value sealed by the Rust services opens here`() {
        // nonce 00..0b, key 32 x 0x07, member m-1; the same vector is in services/user/auth/src/mfa.rs.
        val stored = StoredTotp("AAECAwQFBgcICQoLKbPaRCg/7nFOgtSu0WxZzNYEj74mAdB0BRcyykJEH5TeZQBh", 1)
        assertContentEquals(secret, sealer().open("m-1", stored))
    }

    @Test
    fun `a rotated key still opens old secrets and seals with the new version`() {
        val stored = sealer().seal("m-1", secret)
        val rotated = sealer(mfa(key(9), 2, "1:${key(7)}"))
        assertEquals(2, rotated.currentVersion.toInt())
        assertContentEquals(secret, rotated.open("m-1", stored))
        val resealed = rotated.seal("m-1", secret)
        assertEquals(2, resealed.keyVersion.toInt())
        val retired = sealer(mfa(key(9), 2))
        assertNull(retired.open("m-1", stored))
        assertContentEquals(secret, retired.open("m-1", resealed))
    }

    @Test
    fun `enabled needs a 32-byte Base64 key`() {
        assertTrue(AesGcmSecretSealer.keysOf(AuthProperties.Mfa()).isEmpty())
        for (key in listOf("", "  ", "%%%", "AAAA")) {
            val e = assertFailsWith<IllegalArgumentException> { AesGcmSecretSealer.keysOf(mfa(key)) }
            assertTrue(e.message!!.contains("APP__AUTH__MFA__ENCRYPTION_KEY"), e.message)
        }
    }

    @Test
    fun `versions and previous keys are checked`() {
        val k = key(1)
        val cases =
            listOf(
                mfa(version = 0) to "APP__AUTH__MFA__KEY_VERSION",
                mfa(version = 40000) to "APP__AUTH__MFA__KEY_VERSION",
                mfa(version = 2, previous = "nothing") to "APP__AUTH__MFA__PREVIOUS_KEYS",
                mfa(version = 2, previous = "x:$k") to "APP__AUTH__MFA__PREVIOUS_KEYS",
                mfa(version = 2, previous = "0:$k") to "APP__AUTH__MFA__PREVIOUS_KEYS",
                mfa(version = 2, previous = "2:$k") to "APP__AUTH__MFA__PREVIOUS_KEYS",
                mfa(version = 3, previous = "1:$k,1:$k") to "APP__AUTH__MFA__PREVIOUS_KEYS",
                mfa(version = 2, previous = "1:AAAA") to "APP__AUTH__MFA__PREVIOUS_KEYS",
                mfa(version = 2, previous = "1:%%%") to "APP__AUTH__MFA__PREVIOUS_KEYS",
            )
        for ((mfa, names) in cases) {
            val e = assertFailsWith<IllegalArgumentException> { AesGcmSecretSealer.keysOf(mfa) }
            assertTrue(e.message!!.contains(names), "$mfa: ${e.message}")
        }
        assertEquals(3, sealer(mfa(version = 3, previous = " 1:$k , 2:$k ,")).currentVersion.toInt())
    }
}
