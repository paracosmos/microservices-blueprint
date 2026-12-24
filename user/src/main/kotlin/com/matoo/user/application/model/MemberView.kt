package com.matoo.user.application.model

import com.matoo.user.domain.model.user.User

/** What GET /api/v1/users/me shows. */
data class MemberView(
    val id: String,
    val email: String?,
    val nickname: String,
    /** `ko` or `en`: the language of mail and push. */
    val locale: String,
    /** The photo to show; null when the member has none. */
    val avatar: AvatarView? = null,
)

/** [upload] is the address of the member's own photo. */
fun User.toView(upload: String? = null): MemberView =
    MemberView(id = userId, email = email, nickname = name().orEmpty(), locale = locale.tag, avatar = avatar(upload))
