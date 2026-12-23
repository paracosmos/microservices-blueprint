package com.matoo.user.adapter.`in`.auth

import com.matoo.auth.application.model.OAuthSigninRequest
import com.matoo.auth.application.port.out.ExternalSignIn
import com.matoo.auth.application.port.out.LinkResult
import com.matoo.auth.application.port.out.MemberPort
import com.matoo.auth.application.port.out.MfaAccount
import com.matoo.auth.application.port.out.PasswordChangeResult
import com.matoo.auth.application.port.out.SignInMethods
import com.matoo.auth.application.port.out.StoredTotp
import com.matoo.auth.domain.model.Member
import com.matoo.auth.domain.model.OAuthProvider
import com.matoo.user.application.model.LocalSigninCommand
import com.matoo.user.application.model.OAuthSignin
import com.matoo.user.application.model.OAuthSigninCommand
import com.matoo.user.application.model.PasswordChange
import com.matoo.user.application.model.SigninQuery
import com.matoo.user.application.model.TotpSecret
import com.matoo.user.application.model.localeOrDefault
import com.matoo.user.application.port.`in`.TotpUseCase
import com.matoo.user.application.port.`in`.UserUseCase
import com.matoo.user.domain.model.SupportedLocale
import com.matoo.user.domain.model.provider.ProviderKey
import com.matoo.user.domain.model.user.LinkOutcome
import com.matoo.user.domain.model.user.UnlinkOutcome
import org.springframework.stereotype.Component

/** Serves the auth module's member lookups in-process, straight from the user use case. */
@Component
class AuthMemberAdapter(
    private val userUseCase: UserUseCase,
    private val totpUseCase: TotpUseCase,
) : MemberPort {
    override suspend fun verify(
        email: String,
        password: String,
    ): Member? = userUseCase.signinLocal(LocalSigninCommand(email = email, password = password))?.toMember()

    override fun acceptsLocale(locale: String): Boolean = SupportedLocale.parseOrNull(locale) != null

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
        userUseCase.signInMethods(memberId)?.let { SignInMethods(it.password, it.emailVerified, it.providers) }

    override suspend fun unlinkOAuth(
        memberId: String,
        provider: OAuthProvider,
    ): LinkResult =
        when (userUseCase.unlinkOAuth(memberId, provider.toKey())) {
            UnlinkOutcome.REMOVED -> LinkResult.DONE
            UnlinkOutcome.NOT_LINKED -> LinkResult.NOT_LINKED
            UnlinkOutcome.LAST_METHOD -> LinkResult.LAST_METHOD
            UnlinkOutcome.NOT_FOUND -> LinkResult.NOT_FOUND
        }

    override suspend fun mfaAccount(memberId: String): MfaAccount? =
        totpUseCase.find(memberId)?.let { record ->
            MfaAccount(
                email = record.email,
                totp = record.secret?.let { StoredTotp(it.sealed, it.keyVersion) },
                recoveryCodesLeft = record.recoveryCodesLeft,
            )
        }

    override suspend fun enableTotp(
        memberId: String,
        totp: StoredTotp,
        step: Long,
        recoveryHashes: List<String>,
    ): Boolean = totpUseCase.enable(memberId, TotpSecret(totp.sealed, totp.keyVersion), step, recoveryHashes)

    override suspend fun disableTotp(memberId: String): Boolean = totpUseCase.disable(memberId)

    override suspend fun spendTotpStep(
        memberId: String,
        step: Long,
    ): Boolean = totpUseCase.spendStep(memberId, step)

    override suspend fun spendRecoveryCode(
        memberId: String,
        hash: String,
    ): Boolean = totpUseCase.spendRecoveryCode(memberId, hash)

    override suspend fun replaceRecoveryCodes(
        memberId: String,
        hashes: List<String>,
    ): Boolean = totpUseCase.replaceRecoveryCodes(memberId, hashes)

    override suspend fun active(memberId: String): Member? = userUseCase.findActive(memberId)?.toMember()

    override suspend fun passwordMatches(
        memberId: String,
        current: String,
    ): PasswordChangeResult? = userUseCase.checkPassword(memberId, current)?.toResult()

    override suspend fun changePassword(
        memberId: String,
        current: String,
        new: String,
    ): PasswordChangeResult = userUseCase.changePassword(memberId, current, new).toResult()

    private fun PasswordChange.toResult(): PasswordChangeResult =
        when (this) {
            PasswordChange.CHANGED -> PasswordChangeResult.CHANGED
            PasswordChange.WRONG_PASSWORD -> PasswordChangeResult.WRONG_PASSWORD
            PasswordChange.NO_PASSWORD -> PasswordChangeResult.NO_PASSWORD
            PasswordChange.NOT_FOUND -> PasswordChangeResult.NOT_FOUND
        }

    private fun OAuthSigninRequest.toCommand() =
        OAuthSigninCommand(
            email = email.value,
            oauthProvider = oauthProvider.toKey(),
            providerUid = providerUid,
            providerName = providerName,
            providerPicture = providerPicture,
            locale = localeOrDefault(locale),
        )

    private fun OAuthProvider.toKey(): ProviderKey =
        when (this) {
            OAuthProvider.GOOGLE -> ProviderKey.GOOGLE
            OAuthProvider.GITHUB -> ProviderKey.GITHUB
        }

    private fun SigninQuery.toMember() = Member(id = userId, role = role)
}
