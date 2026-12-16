package com.matoo.user.application.model

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode
import java.net.IDN
import java.net.URI
import java.util.Base64

/** A browser's push subscription (W3C Push API `PushSubscription`), checked by [of]. */
data class PushSubscribeCommand(
    val endpoint: String,
    val p256dh: String,
    val auth: String,
) {
    companion object {
        /** Longest endpoint URL kept (the column width). */
        const val MAX_ENDPOINT_LENGTH = 500

        /** Length of the subscription's P-256 public key (uncompressed point). */
        const val P256DH_BYTES = 65

        /** Length of the subscription's authentication secret. */
        const val AUTH_BYTES = 16

        private const val HTTPS_PORT = 443

        /**
         * Push services a subscription may point at, so the server never sends to an address a client picked
         * (SSRF). An entry starting with `.` matches any subdomain.
         */
        val PUSH_SERVICE_HOSTS =
            listOf(
                "fcm.googleapis.com",
                "updates.push.services.mozilla.com",
                ".notify.windows.com",
                ".push.apple.com",
            )

        /** Checks the endpoint against [PUSH_SERVICE_HOSTS] and the key sizes; 400 otherwise. */
        fun of(
            endpoint: String,
            p256dh: String,
            auth: String,
        ): PushSubscribeCommand {
            val url = endpoint.trim()
            if (!isPushService(url)) {
                throw DomainException(ErrorCode.BAD_REQUEST, "endpoint must be an https URL of a known push service")
            }
            return PushSubscribeCommand(
                endpoint = url,
                p256dh = key(p256dh, "keys.p256dh", P256DH_BYTES),
                auth = key(auth, "keys.auth", AUTH_BYTES),
            )
        }

        private fun key(
            value: String,
            name: String,
            bytes: Int,
        ): String {
            val trimmed = value.trim().trimEnd('=')
            val decoded = runCatching { Base64.getUrlDecoder().decode(trimmed) }.getOrNull()
            if (decoded?.size != bytes) throw DomainException(ErrorCode.BAD_REQUEST, "$name must be $bytes bytes in base64url")
            return trimmed
        }

        /** Whether [endpoint] is an https URL, without credentials or a port other than 443, on an allowed host. */
        fun isPushService(endpoint: String): Boolean {
            val host =
                endpoint
                    .takeIf { it.length <= MAX_ENDPOINT_LENGTH && it.none { c -> c.isWhitespace() || c.isISOControl() } }
                    ?.let { runCatching { URI(it) }.getOrNull() }
                    ?.takeIf(::isPlainHttps)
                    ?.host
                    ?.let { runCatching { IDN.toASCII(it).lowercase() }.getOrNull() }
                    ?: return false
            return PUSH_SERVICE_HOSTS.any { allowed ->
                if (allowed.startsWith(".")) host.endsWith(allowed) && host.length > allowed.length else host == allowed
            }
        }

        private fun isPlainHttps(uri: URI): Boolean =
            uri.scheme == "https" && uri.rawUserInfo == null && (uri.port == -1 || uri.port == HTTPS_PORT)
    }
}
