package com.matoo.user.adapter.`in`.auth

import com.matoo.auth.application.port.out.ExternalSignIn
import com.matoo.auth.application.port.out.LinkResult
import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.MfaAccount
import com.matoo.auth.application.port.out.PasswordChangeResult
import com.matoo.auth.application.port.out.SignInMethods
import com.matoo.auth.domain.model.Member
import com.matoo.core.dto.OAuthProvider
import com.matoo.core.dto.user.OAuthSigninRequest
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.OAuthSignin
import com.matoo.user.application.model.PasswordChange
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.model.toCommand
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.domain.model.user.LinkOutcome
import com.matoo.user.domain.model.user.UnlinkOutcome
import org.springframework.stereotype.Component

/** Serves the auth module's member lookups in-process, straight from the user use case. */
@Component
class AuthMemberAdapter(
    private val userUseCase: UserUseCase,
) : MemberPort {
    override suspend fun verify(
        email: String,
        password: String,
    ): Member? = userUseCase.signinLocal(LocalSigninCommand(email = email, password = password))?.toMember()

    override suspend fun signinOAuth(body: OAuthSigninRequest): ExternalSignIn =
        when (val outcome = userUseCase.signinOAuth(body.toCommand())) {
            is OAuthSignin.SignedIn -> ExternalSignIn.SignedIn(outcome.member.toMember())
            is OAuthSignin.LinkRequired -> ExternalSignIn.LinkRequired(outcome.userId)
        }

    override suspend fun linkOAuth(
        memberId: String,
        body: OAuthSigninRequest,
    ): LinkResult =
        when (userUseCase.linkOAuth(memberId, body.toCommand())) {
            LinkOutcome.LINKED -> LinkResult.DONE
            LinkOutcome.TAKEN_BY_OTHER -> LinkResult.TAKEN_BY_OTHER
            LinkOutcome.PROVIDER_IN_USE -> LinkResult.PROVIDER_IN_USE
            LinkOutcome.NOT_FOUND -> LinkResult.NOT_FOUND
        }

    override suspend fun signInMethods(memberId: String): SignInMethods? =
        userUseCase.signInMethods(memberId)?.let { SignInMethods(it.password, it.providers) }

    override suspend fun unlinkOAuth(
        memberId: String,
        provider: OAuthProvider,
    ): LinkResult =
        when (userUseCase.unlinkOAuth(memberId, provider)) {
            UnlinkOutcome.REMOVED -> LinkResult.DONE
            UnlinkOutcome.NOT_LINKED -> LinkResult.NOT_LINKED
            UnlinkOutcome.LAST_METHOD -> LinkResult.LAST_METHOD
            UnlinkOutcome.NOT_FOUND -> LinkResult.NOT_FOUND
        }

    override suspend fun mfaAccount(memberId: String): MfaAccount? =
        userUseCase.totp(memberId)?.let { MfaAccount(email = it.email, totpSecret = it.sealedSecret) }

    override suspend fun setTotpSecret(
        memberId: String,
        sealed: String?,
    ): Boolean = userUseCase.setTotpSecret(memberId, sealed)

    override suspend fun active(memberId: String): Member? = userUseCase.findActive(memberId)?.toMember()

    override suspend fun changePassword(
        memberId: String,
        current: String,
        new: String,
    ): PasswordChangeResult =
        when (userUseCase.changePassword(memberId, current, new)) {
            PasswordChange.CHANGED -> PasswordChangeResult.CHANGED
            PasswordChange.WRONG_PASSWORD -> PasswordChangeResult.WRONG_PASSWORD
            PasswordChange.NO_PASSWORD -> PasswordChangeResult.NO_PASSWORD
            PasswordChange.NOT_FOUND -> PasswordChangeResult.NOT_FOUND
        }

    private fun SigninQuery.toMember() = Member(id = userId, role = role)
}
