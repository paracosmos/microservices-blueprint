package com.matoo.user.application.model

import com.matoo.core.constant.IdType
import com.matoo.user.domain.model.provider.Provider
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.User
import java.net.URI

/** The photo a member shows; [source] is `upload`, `google` or `github`. */
data class AvatarView(
    val url: String,
    val source: String,
) {
    companion object {
        const val UPLOAD = "upload"
    }
}

/** An uploaded photo whose member is gone. */
data class OrphanedPhoto(
    val userId: IdType,
    val url: String,
)

private const val MAX_PHOTO_URL = 2048

/** The providers' own image hosts; a link elsewhere is not shown. */
private val PHOTO_HOSTS =
    mapOf(
        ProviderKey.GOOGLE to listOf("lh3", "lh4", "lh5", "lh6").map { "$it.googleusercontent.com" },
        ProviderKey.GITHUB to listOf("avatars.githubusercontent.com"),
    )

/** The photo to show: [upload], else that of the provider linked last that has one. */
fun User.avatar(upload: String?): AvatarView? =
    shownPhoto(
        upload,
        providers()
            .sortedWith(compareByDescending<Provider> { it.createdAt }.thenBy { it.providerKey.name })
            .map { it.providerKey to it.providerPicture },
    )

/** As [avatar], from the providers' photos with the one linked last first. */
fun shownPhoto(
    upload: String?,
    linked: List<Pair<ProviderKey, String?>>,
): AvatarView? =
    upload?.let { AvatarView(it, AvatarView.UPLOAD) }
        ?: linked.firstNotNullOfOrNull { (provider, url) ->
            url?.takeIf { isProviderPhoto(provider, it) }?.let { AvatarView(it, provider.name.lowercase()) }
        }

private fun isProviderPhoto(
    provider: ProviderKey,
    url: String,
): Boolean {
    if (url.length > MAX_PHOTO_URL) return false
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    // The authority is the host alone: no port, no user.
    return uri.scheme == "https" && uri.rawAuthority in PHOTO_HOSTS[provider].orEmpty()
}
