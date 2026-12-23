package com.matoo.user.application.model

import com.matoo.user.domain.model.user.User

/** What GET /api/v1/users/me shows. */
data class MemberView(
    val id: String,
    val email: String?,
    val nickname: String,
    /** `ko` or `en`: the language of mail and push. */
    val locale: String,
)

fun User.toView(): MemberView = MemberView(id = userId, email = email, nickname = name().orEmpty(), locale = locale.tag)
