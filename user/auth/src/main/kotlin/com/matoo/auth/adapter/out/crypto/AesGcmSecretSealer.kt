package com.matoo.auth.adapter.out.crypto

import com.matoo.auth.application.port.out.SecretSealerPort
import com.matoo.auth.application.port.out.StoredTotp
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
 * Seals with the current key (APP__AUTH__MFA__ENCRYPTION_KEY, version APP__AUTH__MFA__KEY_VERSION) and opens
 * with the key of the stored version, retired ones from APP__AUTH__MFA__PREVIOUS_KEYS included. The same
 * format as the Rust services. Enabled without usable keys, the service stops at startup.
 */
@Component
class AesGcmSecretSealer(
    properties: AuthProperties,
) : SecretSealerPort {
    /** The current key first, then the retired ones; empty while MFA is off. */
    private val keys: List<Pair<Short, SecretKeySpec>> = keysOf(properties.mfa)
    private val random = SecureRandom()

    override val currentVersion: Short get() = checkNotNull(keys.firstOrNull()) { "auth.mfa is off" }.first

    override fun seal(
        memberId: String,
        secret: ByteArray,
    ): StoredTotp {
        val (version, key) = checkNotNull(keys.firstOrNull()) { "auth.mfa is off" }
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, key, nonce, memberId)
        return StoredTotp(Base64.getEncoder().encodeToString(nonce + cipher.doFinal(secret)), version)
    }

    override fun open(
        memberId: String,
        stored: StoredTotp,
    ): ByteArray? {
        val key = keys.firstOrNull { it.first == stored.keyVersion }?.second ?: return null
        val bytes = runCatching { Base64.getDecoder().decode(stored.sealed) }.getOrNull() ?: return null
        if (bytes.size < NONCE_BYTES + TAG_BITS / Byte.SIZE_BITS) return null
        return try {
            cipher(Cipher.DECRYPT_MODE, key, bytes.copyOfRange(0, NONCE_BYTES), memberId)
                .doFinal(bytes, NONCE_BYTES, bytes.size - NONCE_BYTES)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun cipher(
        mode: Int,
        key: SecretKeySpec,
        nonce: ByteArray,
        memberId: String,
    ): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(memberId.toByteArray())
        }

    companion object {
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val KEY_BYTES = 32
        private const val PREFIX = "auth.mfa is enabled: "

        /** The keys when MFA is enabled, current first; empty when off. Throws for an enabled MFA without usable keys. */
        fun keysOf(mfa: AuthProperties.Mfa): List<Pair<Short, SecretKeySpec>> {
            if (!mfa.enabled) return emptyList()
            val raw = mfa.encryptionKey.trim()
            require(raw.isNotEmpty()) { "${PREFIX}set APP__AUTH__MFA__ENCRYPTION_KEY" }
            val current = versionOf(mfa.keyVersion.toString(), "APP__AUTH__MFA__KEY_VERSION must be 1 to 32767")
            val keys =
                mutableListOf(
                    current to
                        keyOf(
                            raw,
                            "APP__AUTH__MFA__ENCRYPTION_KEY is not Base64",
                            "APP__AUTH__MFA__ENCRYPTION_KEY must be 32 bytes (openssl rand -base64 32)",
                        ),
                )
            for (entry in mfa.previousKeys
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }) {
                val parts = entry.split(':', limit = 2)
                require(parts.size == 2) { "${PREFIX}APP__AUTH__MFA__PREVIOUS_KEYS entries are <version>:<base64 key>" }
                val version = versionOf(parts[0], "APP__AUTH__MFA__PREVIOUS_KEYS versions must be 1 to 32767")
                require(keys.none { it.first == version }) {
                    "${PREFIX}APP__AUTH__MFA__PREVIOUS_KEYS repeats a version or the current APP__AUTH__MFA__KEY_VERSION"
                }
                keys +=
                    version to
                    keyOf(
                        parts[1],
                        "APP__AUTH__MFA__PREVIOUS_KEYS holds a key that is not Base64",
                        "APP__AUTH__MFA__PREVIOUS_KEYS keys must be 32 bytes",
                    )
            }
            return keys
        }

        private fun versionOf(
            raw: String,
            message: String,
        ): Short =
            raw
                .trim()
                .toShortOrNull()
                ?.takeIf { it >= 1 }
                ?: throw IllegalArgumentException(PREFIX + message)

        private fun keyOf(
            raw: String,
            notBase64: String,
            wrongLength: String,
        ): SecretKeySpec {
            val bytes =
                runCatching { Base64.getDecoder().decode(raw.trim()) }.getOrNull()
                    ?: throw IllegalArgumentException(PREFIX + notBase64)
            require(bytes.size == KEY_BYTES) { PREFIX + wrongLength }
            return SecretKeySpec(bytes, "AES")
        }
    }
}
