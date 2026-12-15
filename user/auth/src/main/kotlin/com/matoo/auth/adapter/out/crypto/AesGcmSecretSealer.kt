package com.matoo.auth.adapter.out.crypto

import com.matoo.auth.application.port.out.SecretSealerPort
import com.matoo.auth.infrastructure.config.AuthProperties
import org.springframework.stereotype.Component
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM (NIST SP 800-38D) with the JDK's provider: `Base64(nonce(12) || ciphertext || tag(16))`, a fresh
 * random nonce per seal and the member id as additional data, so a value moved to another row does not open.
 * The same format as the Rust services. Enabled without a 32-byte key, the service stops at startup.
 */
@Component
class AesGcmSecretSealer(
    properties: AuthProperties,
) : SecretSealerPort {
    private val key: SecretKeySpec? = keyOf(properties.mfa)
    private val random = SecureRandom()

    override fun seal(
        memberId: String,
        secret: ByteArray,
    ): String {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, nonce, memberId)
        return Base64.getEncoder().encodeToString(nonce + cipher.doFinal(secret))
    }

    override fun open(
        memberId: String,
        sealed: String,
    ): ByteArray? {
        val bytes = runCatching { Base64.getDecoder().decode(sealed) }.getOrNull() ?: return null
        if (bytes.size < NONCE_BYTES + TAG_BITS / Byte.SIZE_BITS) return null
        return try {
            cipher(Cipher.DECRYPT_MODE, bytes.copyOfRange(0, NONCE_BYTES), memberId)
                .doFinal(bytes, NONCE_BYTES, bytes.size - NONCE_BYTES)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun cipher(
        mode: Int,
        nonce: ByteArray,
        memberId: String,
    ): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, checkNotNull(key) { "auth.mfa is off" }, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(memberId.toByteArray())
        }

    companion object {
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val KEY_BYTES = 32

        /** The key when MFA is enabled; null when off. Throws for an enabled MFA without a usable key. */
        fun keyOf(mfa: AuthProperties.Mfa): SecretKeySpec? {
            if (!mfa.enabled) return null
            val raw = mfa.encryptionKey.trim()
            require(raw.isNotEmpty()) { "auth.mfa is enabled: set APP__AUTH__MFA__ENCRYPTION_KEY" }
            val bytes =
                runCatching { Base64.getDecoder().decode(raw) }.getOrNull()
                    ?: throw IllegalArgumentException("auth.mfa is enabled: APP__AUTH__MFA__ENCRYPTION_KEY is not Base64")
            require(bytes.size == KEY_BYTES) {
                "auth.mfa is enabled: APP__AUTH__MFA__ENCRYPTION_KEY must be 32 bytes (openssl rand -base64 32)"
            }
            return SecretKeySpec(bytes, "AES")
        }
    }
}
