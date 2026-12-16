package com.matoo.user.application.model

/** A stored password reset; [identitiesRemoved] counts the providers unlinked because the email was not verified before. */
data class PasswordReset(
    val identitiesRemoved: Int,
)
