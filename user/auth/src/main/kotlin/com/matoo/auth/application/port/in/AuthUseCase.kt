package com.matoo.auth.application.port.`in`

import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.domain.model.SessionTokens

interface AuthUseCase {
    suspend fun signIn(
        email: String,
        password: String,
    ): SessionTokens

    suspend fun refresh(refreshToken: String): SessionTokens

    suspend fun signOut(refreshToken: String)

    suspend fun oauth(model: OAuthRequestModel): SessionTokens

    /** Changes the password and ends every refresh session of the member. */
    suspend fun changePassword(
        memberId: String,
        current: String,
        new: String,
    )
}
