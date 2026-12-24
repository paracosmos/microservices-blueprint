package com.matoo.auth.application.port.out

import com.matoo.auth.domain.model.OAuthProvider

/** A provider identity waiting to be linked once its member signs in. */
data class PendingLink(
    val memberId: String,
    val provider: OAuthProvider,
    val subject: String,
    /** The provider's verified email. */
    val email: String,
    val picture: String? = null,
)

/** Short-lived pending links, handed to the client as an opaque token. */
interface PendingLinkPort {
    /** Keeps [link] for ten minutes and returns its token. */
    suspend fun save(link: PendingLink): String

    /** Returns and forgets the link; null when unknown or expired. */
    suspend fun take(token: String): PendingLink?
}
