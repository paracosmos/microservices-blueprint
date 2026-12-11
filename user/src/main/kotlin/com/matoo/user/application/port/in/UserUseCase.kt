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

    /** Changes the active member's nickname; BAD_REQUEST for an invalid one, NOT_FOUND without the member. */
    suspend fun changeNickname(
        userId: IdType,
        nickname: String,
    ): MemberView

    /** Records every member's snapshot again, so a service that starts a new copy can fill it; returns the batches. */
    suspend fun republishMembers(): Int

    /** Checks [current], then stores [new]; ending the member's sessions is the caller's part. */
    suspend fun changePassword(
        userId: IdType,
        current: String,
        new: String,
    ): PasswordChange
}
