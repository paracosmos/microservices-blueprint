package com.matoo.user.application.port.`in`

import com.matoo.core.constant.IdType
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.MemberView
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.PasswordChange
import com.matoo.user.application.model.SigninQuery

interface UserUseCase {
    suspend fun signupLocal(command: LocalSignupCommand): MemberView

    /** The member for these credentials, or null for an unknown email and a wrong password alike. */
    suspend fun signinLocal(command: LocalSigninCommand): SigninQuery?

    suspend fun signinOAuth(command: OAuthSigninCommand): SigninQuery

    /** The active member, or null when missing or withdrawn. */
    suspend fun findActive(userId: IdType): SigninQuery?

    suspend fun me(userId: IdType): MemberView

    /** Checks [current], then stores [new]; ending the member's sessions is the caller's part. */
    suspend fun changePassword(
        userId: IdType,
        current: String,
        new: String,
    ): PasswordChange

    suspend fun signoff(userId: IdType)

    suspend fun restore(userId: IdType)
}
