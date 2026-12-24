package com.matoo.user.domain.model.provider

import com.matoo.core.constant.IdType
import com.matoo.core.util.CoreUtil
import com.matoo.user.domain.model.user.User
import java.time.Instant

class Provider(
    val providerId: IdType,
    val providerKey: ProviderKey,
    val providerUid: String,
    var providerName: String? = null,
    var providerPicture: String? = null,
    val createdAt: Instant = Instant.now(),
) {
    companion object {
        fun local(user: User): Provider =
            Provider(
                providerId = CoreUtil.generateId(),
                providerKey = ProviderKey.LOCAL,
                providerUid = user.userId,
            )

        fun oauth(
            oauthProvider: ProviderKey,
            uid: String,
            name: String? = null,
            picture: String? = null,
        ): Provider =
            Provider(
                providerId = CoreUtil.generateId(),
                providerKey = oauthProvider,
                providerUid = uid,
                providerName = name,
                providerPicture = picture,
            )
    }

    override fun toString(): String =
        "Provider(id='$providerId', key=$providerKey, uid='$providerUid', providerName='$providerName', providerPicture='$providerPicture')"

    fun hasNameTouched(name: String? = null): Boolean {
        var touched = false
        if (!name.isNullOrBlank() && name != providerName) {
            providerName = name
            touched = true
        }
        return touched
    }

    /** Follows the provider, also when it has no picture any more. */
    fun hasPictureTouched(picture: String? = null): Boolean {
        val current = picture?.takeIf { it.isNotBlank() }
        val touched = current != providerPicture
        providerPicture = current
        return touched
    }
}
