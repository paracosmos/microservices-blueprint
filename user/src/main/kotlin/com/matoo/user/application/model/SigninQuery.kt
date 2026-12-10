package com.matoo.user.application.model

data class SigninQuery(
    val userId: String,
    val email: String,
    val role: String? = null,
)
