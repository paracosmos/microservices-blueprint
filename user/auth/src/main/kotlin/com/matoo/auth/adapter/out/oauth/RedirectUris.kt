package com.matoo.auth.adapter.out.oauth

import com.matoo.core.support.exception.DomainException
import com.matoo.core.support.exception.ErrorCode

/**
 * The redirect URIs one provider client may use, from a comma-separated setting
 * (`APP__AUTH__OAUTH__<PROVIDER>__REDIRECT_URI`), for example the web callback and a native app's.
 * The first is the default. A requested one must match an entry exactly (RFC 9700 section 4.1.3);
 * the provider then checks it against the URI that started the flow. Same rules as the Rust services.
 */
class RedirectUris(
    setting: String,
) {
    val uris: List<String> = setting.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** The requested URI when it is allowed, the default when none is requested; 400 otherwise. */
    fun resolve(requested: String?): String {
        if (requested == null) {
            return uris.firstOrNull() ?: throw IllegalStateException("no redirect URI is configured")
        }
        if (requested in uris) return requested
        throw DomainException(ErrorCode.BAD_REQUEST, "redirectUri is not an allowed redirect URI")
    }

    /** The configured list; blank when nothing is set. */
    override fun toString(): String = uris.joinToString(",")
}
