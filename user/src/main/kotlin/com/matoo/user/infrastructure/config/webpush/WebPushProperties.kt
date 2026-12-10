package com.matoo.user.infrastructure.config.webpush

import nl.martijndwars.webpush.Utils
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI
import java.security.KeyPair
import java.security.Security
import java.security.Signature

/**
 * Web push settings. Off by default (APP__PUSH__ENABLED): sends are then only logged. Turned on, a missing key,
 * keys that do not form a pair, or a subject that is not a `mailto:` address or an `https://` URL stop startup.
 */
@ConfigurationProperties(prefix = "webpush")
data class WebPushProperties(
    val enabled: Boolean = false,
    val vapid: Vapid,
) {
    /** VAPID key pair in base64url (uncompressed P-256 public key, raw private key) and the contact (RFC 8292). */
    data class Vapid(
        val publicKey: String,
        val privateKey: String,
        val subject: String = DEFAULT_SUBJECT,
    ) {
        /** The subject; an empty value (an empty APP__PUSH__SUBJECT) keeps the default. */
        val contact: String get() = subject.trim().ifEmpty { DEFAULT_SUBJECT }
    }

    companion object {
        const val DEFAULT_SUBJECT = "mailto:admin@example.com"
    }

    init {
        if (enabled) {
            require(vapid.publicKey.isNotBlank()) { "web push is enabled but VAPID_PUBLIC_KEY is empty" }
            require(vapid.privateKey.isNotBlank()) { "web push is enabled but VAPID_PRIVATE_KEY is empty" }
            require(isContact(vapid.contact)) { "push subject must be a mailto: address or an https:// URL" }
            val pair = runCatching { keyPair() }.getOrNull()
            require(pair != null && signsAndVerifies(pair)) { "VAPID_PUBLIC_KEY and VAPID_PRIVATE_KEY do not form a P-256 key pair" }
        }
    }

    fun keyPair(): KeyPair {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
        return KeyPair(Utils.loadPublicKey(vapid.publicKey.trim()), Utils.loadPrivateKey(vapid.privateKey.trim()))
    }

    private fun signsAndVerifies(pair: KeyPair): Boolean {
        val message = "vapid".toByteArray()
        val signature =
            Signature.getInstance("SHA256withECDSA").run {
                initSign(pair.private)
                update(message)
                sign()
            }
        return Signature.getInstance("SHA256withECDSA").run {
            initVerify(pair.public)
            update(message)
            verify(signature)
        }
    }

    private fun isContact(subject: String): Boolean =
        if (subject.startsWith("mailto:")) {
            val address = subject.removePrefix("mailto:")
            address.substringBefore('@', "").isNotEmpty() && address.substringAfter('@', "").isNotEmpty()
        } else {
            subject.startsWith("https://") && runCatching { URI(subject).host }.getOrNull()?.isNotEmpty() == true
        }
}
