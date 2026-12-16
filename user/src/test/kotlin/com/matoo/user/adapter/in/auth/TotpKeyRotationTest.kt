package com.matoo.user.adapter.`in`.auth

import com.matoo.auth.adapter.out.crypto.AesGcmSecretSealer
import com.matoo.auth.application.port.out.StoredTotp
import com.matoo.auth.infrastructure.config.AuthProperties
import com.matoo.user.application.model.TotpSecret
import kotlinx.coroutines.runBlocking
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TotpKeyRotationTest {
    private fun key(byte: Int): String = Base64.getEncoder().encodeToString(ByteArray(32) { byte.toByte() })

    private fun properties(
        version: Int,
        current: String,
        previous: String = "",
    ) = AuthProperties(mfa = AuthProperties.Mfa(enabled = true, encryptionKey = current, keyVersion = version, previousKeys = previous))

    private val secret = "12345678901234567890".toByteArray()

    @Test
    fun `older secrets are sealed again with the current key, once`() =
        runBlocking {
            val totp = InMemoryTotp()
            val old = AesGcmSecretSealer(properties(1, key(7)))
            for (id in listOf("m-1", "m-2")) {
                totp.secrets[id] = old.seal(id, secret).let { TotpSecret(it.sealed, it.keyVersion) }
            }
            val rotated = properties(2, key(9), "1:${key(7)}")
            val sealer = AesGcmSecretSealer(rotated)

            assertEquals(TotpKeyRotation.Result(2, 0, 2), TotpKeyRotation(rotated, sealer, totp).reencrypt())
            assertEquals(TotpKeyRotation.Result(0, 0, 2), TotpKeyRotation(rotated, sealer, totp).reencrypt())

            val retired = properties(2, key(9))
            val stored = totp.secrets.getValue("m-1").let { StoredTotp(it.sealed, it.keyVersion) }
            assertContentEquals(secret, AesGcmSecretSealer(retired).open("m-1", stored))
        }

    @Test
    fun `a secret whose key is gone is counted as failed`() =
        runBlocking {
            val totp = InMemoryTotp()
            totp.secrets["m-1"] = AesGcmSecretSealer(properties(1, key(7))).seal("m-1", secret).let { TotpSecret(it.sealed, it.keyVersion) }
            val rotated = properties(2, key(9))

            assertEquals(TotpKeyRotation.Result(0, 1, 2), TotpKeyRotation(rotated, AesGcmSecretSealer(rotated), totp).reencrypt())
        }

    @Test
    fun `it needs MFA on`() =
        runBlocking {
            val off = AuthProperties()
            assertFailsWith<IllegalStateException> { TotpKeyRotation(off, AesGcmSecretSealer(off), InMemoryTotp()).reencrypt() }
        }
}
