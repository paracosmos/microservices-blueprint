package com.matoo.auth.adapter.out.crypto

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
    private fun sealer(key: ByteArray = ByteArray(32) { 7 }) =
        AesGcmSecretSealer(
            AuthProperties(mfa = AuthProperties.Mfa(enabled = true, encryptionKey = Base64.getEncoder().encodeToString(key))),
        )

    private val secret = "12345678901234567890".toByteArray()

    @Test
    fun `a sealed secret opens only for its member and key`() {
        val sealer = sealer()
        val sealed = sealer.seal("m-1", secret)
        assertEquals(64, sealed.length, "fits VARCHAR(128) with room")
        assertNotEquals(sealed, sealer.seal("m-1", secret), "fresh nonce")
        assertContentEquals(secret, sealer.open("m-1", sealed))
        assertNull(sealer.open("m-2", sealed), "bound to the row")
        assertNull(sealer(ByteArray(32) { 8 }).open("m-1", sealed))
        assertNull(sealer.open("m-1", "not base64!"))
        assertNull(sealer.open("m-1", "AAAA"))
    }

    @Test
    fun `a value sealed by the Rust services opens here`() {
        // nonce 00..0b, key 32 x 0x07, member m-1; the same vector is in services/user/auth/src/mfa.rs.
        val sealed = "AAECAwQFBgcICQoLKbPaRCg/7nFOgtSu0WxZzNYEj74mAdB0BRcyykJEH5TeZQBh"
        assertContentEquals(secret, sealer().open("m-1", sealed))
    }

    @Test
    fun `enabled needs a 32-byte Base64 key`() {
        assertNull(AesGcmSecretSealer.keyOf(AuthProperties.Mfa()))
        for (key in listOf("", "  ", "%%%", "AAAA")) {
            val e =
                assertFailsWith<IllegalArgumentException> {
                    AesGcmSecretSealer.keyOf(
                        AuthProperties.Mfa(enabled = true, encryptionKey = key),
                    )
                }
            assertTrue(e.message!!.contains("APP__AUTH__MFA__ENCRYPTION_KEY"), e.message)
        }
    }
}
