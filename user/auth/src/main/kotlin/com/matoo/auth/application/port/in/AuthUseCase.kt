package com.matoo.auth.application.port.`in`

import com.matoo.auth.application.model.OAuthRequestModel
import com.matoo.auth.application.port.out.SignInMethods
import com.matoo.auth.domain.model.OAuthOutcome
import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.auth.domain.model.SessionTokens
import com.matoo.auth.domain.model.SignInOutcome

interface AuthUseCase {
    /**
     * Signs in; a valid [linkToken] of this member also links the provider it holds. A member with TOTP on
     * gets an mfaToken instead, and the link waits for the code.
     */
    suspend fun signIn(
        email: String,
        password: String,
        linkToken: String? = null,
    ): SignInOutcome

    /** Finishes a sign-in that returned an mfaToken, with a code from the authenticator app. */
    suspend fun verifyMfa(
        mfaToken: String,
        code: String,
    ): SessionTokens

    suspend fun refresh(refreshToken: String): SessionTokens

    suspend fun signOut(refreshToken: String)

    suspend fun oauth(model: OAuthRequestModel): OAuthOutcome

    /** Links the provider account behind the code to the signed-in member. */
    suspend fun linkOAuth(
        memberId: String,
        model: OAuthRequestModel,
    )

    suspend fun signInMethods(memberId: String): SignInMethods

    /** Unlinks a provider; the last way to sign in stays. A member with TOTP on sends a fresh [code]. */
    suspend fun unlinkOAuth(
        memberId: String,
        provider: OAuthProvider,
        code: String? = null,
    )

    /** Changes the password and ends every refresh session of the member. A member with TOTP on sends a fresh [code]. */
    suspend fun changePassword(
        memberId: String,
        current: String,
        new: String,
        code: String? = null,
    )
}
