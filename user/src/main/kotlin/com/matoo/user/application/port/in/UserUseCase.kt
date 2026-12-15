package com.matoo.user.application.port.`in`

import com.matoo.core.constant.IdType
import com.matoo.core.dto.OAuthProvider
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.LocalSignupCommand
import com.matoo.user.application.model.MemberView
import com.matoo.user.application.model.OAuthSignin
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.PasswordChange
import com.matoo.user.application.model.SignInMethodsView
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.model.TotpRecord
import com.matoo.user.domain.model.user.LinkOutcome
import com.matoo.user.domain.model.user.UnlinkOutcome

interface UserUseCase {
    suspend fun signupLocal(command: LocalSignupCommand): MemberView

    /** The member for these credentials, or null for an unknown email and a wrong password alike. */
    suspend fun signinLocal(command: LocalSigninCommand): SigninQuery?

    /**
     * The member linked to the identity; else the active account with the same email when that email is
     * verified (it is linked); else a link request for an unverified account; else a new member.
     */
    suspend fun signinOAuth(command: OAuthSigninCommand): OAuthSignin

    /** Links an identity the signed-in member has just proven at the provider. */
    suspend fun linkOAuth(
        userId: IdType,
        command: OAuthSigninCommand,
    ): LinkOutcome

    /** How the active member signs in; null when there is none. */
    suspend fun signInMethods(userId: IdType): SignInMethodsView?

    /** Unlinks the member's identity of [provider], never the last way to sign in. */
    suspend fun unlinkOAuth(
        userId: IdType,
        provider: OAuthProvider,
    ): UnlinkOutcome

    /** The active member's email and sealed TOTP secret, or null when missing or withdrawn. */
    suspend fun totp(userId: IdType): TotpRecord?

    /** Stores or clears (null) the sealed TOTP secret; false when the member is missing or withdrawn. */
    suspend fun setTotpSecret(
        userId: IdType,
        sealed: String?,
    ): Boolean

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
